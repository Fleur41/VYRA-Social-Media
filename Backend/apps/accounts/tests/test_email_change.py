import re
from datetime import timedelta

import pytest
from django.core import mail
from django.test import Client
from django.utils import timezone
from rest_framework.test import APIClient

from apps.accounts import email_change, services
from apps.accounts.models import EmailChange, SecurityEvent

pytestmark = pytest.mark.django_db
API = "/api/v1"
PASSWORD = "Change-me-9431"


@pytest.fixture
def user(make_user):
    user = make_user("mover")
    user.set_password(PASSWORD)
    user.save()
    return user


@pytest.fixture
def ask(user, client_for, django_capture_on_commit_callbacks):
    def _ask(email="new@example.com", password=PASSWORD):
        mail.outbox.clear()
        with django_capture_on_commit_callbacks(execute=True):
            return client_for(user).post(f"{API}/me/email/", {"email": email, "password": password})

    return _ask


def link_token():
    to_new = next(m for m in mail.outbox if "token=" in m.body)
    return re.search(r"token=(\S+)", to_new.body).group(1)


def confirm(token):
    return APIClient().post(f"{API}/auth/email/verify/confirm/", {"token": token}, format="json")


def test_the_new_address_takes_over_only_once_confirmed(user, ask, django_capture_on_commit_callbacks):
    res = ask(" New@Example.com ")
    assert res.status_code == 202
    assert res.json()["email"] == "mover@example.com"
    assert res.json()["pending"]["email"] == "new@example.com"
    assert {m.to[0] for m in mail.outbox} == {"new@example.com", "mover@example.com"}
    warning = next(m for m in mail.outbox if m.to == ["mover@example.com"])
    assert "token=" not in warning.body and "new@example.com" not in warning.body
    user.refresh_from_db()
    assert user.email == "mover@example.com"

    token = link_token()
    mail.outbox.clear()
    with django_capture_on_commit_callbacks(execute=True):
        assert confirm(token).status_code == 204
    user.refresh_from_db()
    assert user.email == "new@example.com" and user.email_verified
    assert [m.to for m in mail.outbox] == [["mover@example.com"]]
    events = set(SecurityEvent.objects.filter(user=user).values_list("event_type", flat=True))
    assert {"email_change_requested", "email_changed"} <= events
    assert confirm(token).status_code == 400  # works once


def test_the_web_page_confirms_it_too(user, ask):
    ask()
    page = Client().post("/account/verify-email/", {"token": link_token()})
    assert page.status_code == 200
    user.refresh_from_db()
    assert user.email == "new@example.com"


def test_needs_the_password_and_a_free_address(user, ask, make_user):
    make_user("other")
    wrong = ask("other@example.com", password="nope")
    assert wrong.status_code == 400
    assert set(wrong.json()["error"]["details"]) == {"password"}  # says nothing about the address
    for email in ("OTHER@example.com", "Mover@example.com", "not-an-email"):
        assert "email" in ask(email).json()["error"]["details"]
    assert not EmailChange.objects.exists() and not mail.outbox


def test_a_new_request_or_cancelling_ends_the_old_link(user, ask, client_for):
    ask("first@example.com")
    first = link_token()
    ask("second@example.com")
    second = link_token()
    assert confirm(first).status_code == 400
    assert client_for(user).delete(f"{API}/me/email/").status_code == 204
    assert confirm(second).status_code == 400
    assert client_for(user).get(f"{API}/me/email/").json()["pending"] is None


@pytest.mark.parametrize("change", [services.change_password, services.reset_password])
def test_a_new_password_cancels_it(user, ask, change):
    ask()
    token = link_token()
    change(user, "Another-pass-5512", None)
    assert confirm(token).status_code == 400


def test_an_address_taken_in_the_meantime_changes_nothing(user, ask, make_user):
    ask()
    token = link_token()
    taker = make_user("taker")
    taker.email = "new@example.com"
    taker.save()
    assert confirm(token).status_code == 400
    user.refresh_from_db()
    assert user.email == "mover@example.com"


def test_links_expire_and_can_be_sent_again(user, ask, client_for, settings, django_capture_on_commit_callbacks):
    c = client_for(user)
    assert c.post(f"{API}/me/email/resend/").status_code == 404
    ask()
    old = timezone.now() - timedelta(days=settings.EMAIL_VERIFY_DAYS - 1)
    EmailChange.objects.update(requested_at=old)
    mail.outbox.clear()
    with django_capture_on_commit_callbacks(execute=True):
        assert c.post(f"{API}/me/email/resend/").status_code == 202
    assert [m.to for m in mail.outbox] == [["new@example.com"]]  # the old address was already told
    token = link_token()

    EmailChange.objects.update(requested_at=old - timedelta(days=2))
    assert confirm(token).status_code == 400
    assert c.get(f"{API}/me/email/").json()["pending"] is None
    assert c.post(f"{API}/me/email/resend/").status_code == 404
    assert email_change.purge_expired() == 1


def test_a_password_reset_link_sent_to_the_old_address_stops_working(user, ask):
    from django.contrib.auth.tokens import default_token_generator

    reset = default_token_generator.make_token(user)
    ask()
    confirm(link_token())
    user.refresh_from_db()
    assert not default_token_generator.check_token(user, reset)
