import pytest
from django.core.cache import cache
from django.test import Client

from apps.accounts.models import User
from apps.moderation.models import ModerationAction

pytestmark = pytest.mark.django_db
URL = "/account/delete/"
PASSWORD = "Str0ng-pass-123"


@pytest.fixture(autouse=True)
def _fresh_limits():
    cache.clear()
    yield
    cache.clear()


def submit(client, login, password=PASSWORD, confirm=True):
    data = {"login": login, "password": password}
    if confirm:
        data["confirm"] = "on"
    return client.post(URL, data)


def test_page_explains_what_is_deleted_and_kept_with_strict_headers():
    res = Client().get(URL)
    assert res.status_code == 200
    html = res.content.decode()
    assert "Delete your VYRA account" in html
    for text in ("What's deleted right away", "What's kept", "Messages you sent", "Backups", "Download your data"):
        assert text in html
    csp = res["Content-Security-Policy"]
    assert "default-src 'none'" in csp and "frame-ancestors 'none'" in csp and "'nonce-" in csp
    assert "script-src" not in csp  # no scripts on this page at all
    nonce = csp.split("'nonce-")[1].split("'")[0]
    assert f'<style nonce="{nonce}">' in html  # otherwise browsers drop the styles
    assert res["X-Frame-Options"] == "DENY"
    assert "no-store" in res["Cache-Control"]
    assert 'name="csrfmiddlewaretoken"' in html


def test_api_responses_get_no_policy_header(anon):
    assert "Content-Security-Policy" not in anon.get("/api/v1/health/live/")


def test_csrf_is_enforced(make_user):
    make_user("diana")
    res = Client(enforce_csrf_checks=True).post(URL, {"login": "diana", "password": PASSWORD, "confirm": "on"})
    assert res.status_code == 403
    assert User.objects.filter(username="diana").exists()


def test_wrong_password_or_unknown_account_get_the_same_answer(make_user):
    make_user("diana")
    wrong = submit(Client(), "diana", "not-the-password")
    unknown = submit(Client(), "nobody_here")
    assert wrong.status_code == unknown.status_code == 400
    assert "don&#x27;t match an account" in wrong.content.decode()
    assert "don&#x27;t match an account" in unknown.content.decode()
    assert User.objects.filter(username="diana").exists()


def test_confirmation_box_is_required(make_user):
    make_user("diana")
    res = submit(Client(), "diana", confirm=False)
    assert res.status_code == 400 and "Tick the box" in res.content.decode()
    assert User.objects.filter(username="diana").exists()


@pytest.mark.parametrize("login", ["diana", "DIANA@example.com"])
def test_right_credentials_delete_the_account(make_user, create_post, login):
    diana = make_user("diana")
    create_post(diana, caption="bye")
    res = submit(Client(), login)
    assert res.status_code == 200 and "Your account is deleted" in res.content.decode()
    assert not User.objects.filter(pk=diana.pk).exists()


def test_suspended_accounts_can_delete_themselves(make_user):
    diana = make_user("diana")
    ModerationAction.objects.create(kind="suspend", target_user=diana, reason="spam")
    diana.is_active = False
    diana.save(update_fields=["is_active"])
    assert submit(Client(), "diana").status_code == 200
    assert not User.objects.filter(pk=diana.pk).exists()


def test_attempts_are_limited_per_login(make_user, settings):
    settings.WEB_DELETE_MAX_ATTEMPTS = 3
    make_user("diana")
    for _ in range(3):
        assert submit(Client(), "diana", "guess").status_code == 400
    res = submit(Client(), "diana")  # even the right password waits now
    assert res.status_code == 429 and "Too many attempts" in res.content.decode()
    assert User.objects.filter(username="diana").exists()
