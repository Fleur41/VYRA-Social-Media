import re
import time
from unittest import mock

import pytest
from django.core import mail
from django.test import Client
from rest_framework.test import APIClient

from apps.accounts import verification
from apps.accounts.models import SecurityEvent

pytestmark = pytest.mark.django_db
API = "/api/v1"


def token_from(message):
    return re.search(r"token=(\S+)", message.body).group(1)


def test_sign_up_sends_a_link_that_verifies(make_user, django_capture_on_commit_callbacks):
    with django_capture_on_commit_callbacks(execute=True):
        user = make_user("new_person")
    assert len(mail.outbox) == 1 and mail.outbox[0].to == ["new_person@example.com"]
    res = APIClient().post(f"{API}/auth/email/verify/confirm/", {"token": token_from(mail.outbox[0])}, format="json")
    assert res.status_code == 204
    user.refresh_from_db()
    assert user.email_verified
    assert SecurityEvent.objects.filter(user=user, event_type=SecurityEvent.Type.EMAIL_VERIFIED).exists()


def test_resend_and_already_verified(make_user, client_for, django_capture_on_commit_callbacks):
    user = make_user("new_person")
    c = client_for(user)
    with django_capture_on_commit_callbacks(execute=True):
        assert c.post(f"{API}/auth/email/verify/").status_code == 202
    assert len(mail.outbox) == 1
    verification.confirm(token_from(mail.outbox[0]))
    assert c.post(f"{API}/auth/email/verify/").status_code == 204
    assert c.get(f"{API}/me/").json()["email_verified"] is True


def test_bad_expired_or_outdated_tokens_fail(make_user, settings):
    user = make_user("new_person")
    bad = APIClient().post(f"{API}/auth/email/verify/confirm/", {"token": "nope"}, format="json")
    assert bad.status_code == 400 and "token" in bad.json()["error"]["details"]
    old = verification.make_token(user)
    user.email = "changed@example.com"
    user.save(update_fields=["email"])
    assert verification.confirm(old) is None  # the token belongs to the old address
    settings.EMAIL_VERIFY_DAYS = 3
    with mock.patch("django.core.signing.time.time", return_value=time.time() - 4 * 86400):
        stale = verification.make_token(user)
    assert verification.confirm(stale) is None


def test_web_page_needs_a_button_press(make_user):
    user = make_user("new_person")
    token = verification.make_token(user)
    page = APIClient().get(f"/account/verify-email/?token={token}")
    assert page.status_code == 200
    user.refresh_from_db()
    assert not user.email_verified  # link scanners opening the page don't verify
    done = Client().post("/account/verify-email/", {"token": token})
    assert done.status_code == 200 and b"confirmed" in done.content
    user.refresh_from_db()
    assert user.email_verified
