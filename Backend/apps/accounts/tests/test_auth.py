import re

import pytest
from django.core import mail
from rest_framework.test import APIClient

from apps.accounts.models import SecurityEvent, UserSettings

pytestmark = pytest.mark.django_db

PASSWORD = "Str0ng-pass-123"


def register(client, username="simon_muriithi", email="simon@example.com", password=PASSWORD):
    return client.post(
        "/api/v1/auth/register/",
        {
            "username": username,
            "email": email,
            "password": password,
            "display_name": "Simon",
            "birth_date": "1995-04-12",
            "accept_terms": True,
        },
    )


def test_register_returns_user_and_tokens(anon):
    res = register(anon)
    assert res.status_code == 201
    body = res.json()
    assert body["user"]["username"] == "simon_muriithi"
    assert body["user"]["followers_count"] == 0
    assert {"access", "refresh"} <= body["tokens"].keys()
    assert UserSettings.objects.filter(user__username="simon_muriithi").exists()


def test_register_normalises_case_and_rejects_duplicates(anon):
    res = register(anon, username="Simon.M", email="Simon@Example.com")
    assert res.status_code == 201
    assert res.json()["user"]["username"] == "simon.m"
    assert res.json()["user"]["email"] == "simon@example.com"
    assert register(anon, username="bad..name", email="b@example.com").status_code == 400
    dup = register(anon, username="simon.m", email="other@example.com")
    assert dup.status_code == 400
    assert dup.json()["error"]["code"] == "validation_error"
    assert "username" in dup.json()["error"]["details"]
    assert register(anon, username="another", email="SIMON@example.com").status_code == 400


def test_register_rejects_weak_password(anon):
    res = register(anon, password="12345678")
    assert res.status_code == 400


def test_login_with_username_or_email(anon, make_user):
    make_user("kevin")
    for login in ("kevin", "KEVIN", "kevin@example.com"):
        res = anon.post("/api/v1/auth/login/", {"login": login, "password": PASSWORD})
        assert res.status_code == 200, login
        assert res.json()["user"]["username"] == "kevin"


def test_login_failure_is_generic_and_audited(anon, make_user):
    user = make_user("kevin")
    res = anon.post("/api/v1/auth/login/", {"login": "kevin", "password": "wrong"})
    assert res.status_code == 400
    assert "Invalid login or password" in str(res.json())
    unknown = anon.post("/api/v1/auth/login/", {"login": "nobody", "password": "wrong"})
    assert unknown.json() == res.json()
    assert SecurityEvent.objects.filter(user=user, event_type="login_failed").count() == 1


def test_login_is_rate_limited(anon, make_user, settings):
    make_user("kevin")
    settings.REST_FRAMEWORK = {
        **settings.REST_FRAMEWORK,
        "DEFAULT_THROTTLE_RATES": {**settings.REST_FRAMEWORK["DEFAULT_THROTTLE_RATES"], "auth_login": "3/min"},
    }
    from rest_framework.throttling import ScopedRateThrottle

    original = ScopedRateThrottle.THROTTLE_RATES
    ScopedRateThrottle.THROTTLE_RATES = settings.REST_FRAMEWORK["DEFAULT_THROTTLE_RATES"]
    try:
        codes = [anon.post("/api/v1/auth/login/", {"login": "kevin", "password": "x"}).status_code for _ in range(4)]
    finally:
        # Restore the class attribute itself: api_settings still holds the overridden rates at this point.
        ScopedRateThrottle.THROTTLE_RATES = original
    assert codes[:3] == [400, 400, 400]
    assert codes[3] == 429


def test_refresh_rotates_and_old_refresh_is_revoked(anon):
    tokens = register(anon).json()["tokens"]
    res = anon.post("/api/v1/auth/token/refresh/", {"refresh": tokens["refresh"]})
    assert res.status_code == 200
    new = res.json()
    assert new["refresh"] != tokens["refresh"]
    reuse = anon.post("/api/v1/auth/token/refresh/", {"refresh": tokens["refresh"]})
    assert reuse.status_code == 401


def test_logout_blacklists_refresh(anon):
    tokens = register(anon).json()["tokens"]
    client = APIClient()
    client.credentials(HTTP_AUTHORIZATION=f"Bearer {tokens['access']}")
    assert client.post("/api/v1/auth/logout/", {"refresh": tokens["refresh"]}).status_code == 204
    assert anon.post("/api/v1/auth/token/refresh/", {"refresh": tokens["refresh"]}).status_code == 401


def test_logout_all_revokes_access_tokens_immediately(anon):
    tokens = register(anon).json()["tokens"]
    client = APIClient()
    client.credentials(HTTP_AUTHORIZATION=f"Bearer {tokens['access']}")
    assert client.get("/api/v1/me/").status_code == 200
    assert client.post("/api/v1/auth/logout-all/").status_code == 204
    res = client.get("/api/v1/me/")
    assert res.status_code == 401
    assert anon.post("/api/v1/auth/token/refresh/", {"refresh": tokens["refresh"]}).status_code == 401


def test_password_change_revokes_other_sessions_and_returns_new_tokens(anon):
    tokens = register(anon).json()["tokens"]
    client = APIClient()
    client.credentials(HTTP_AUTHORIZATION=f"Bearer {tokens['access']}")
    bad = client.post("/api/v1/auth/password/change/", {"current_password": "nope", "new_password": "An0ther-pass-456"})
    assert bad.status_code == 400
    res = client.post(
        "/api/v1/auth/password/change/", {"current_password": PASSWORD, "new_password": "An0ther-pass-456"}
    )
    assert res.status_code == 200
    assert client.get("/api/v1/me/").status_code == 401  # old access token revoked
    fresh = APIClient()
    fresh.credentials(HTTP_AUTHORIZATION=f"Bearer {res.json()['access']}")
    assert fresh.get("/api/v1/me/").status_code == 200


def test_password_reset_flow(anon, make_user):
    make_user("diana")
    assert anon.post("/api/v1/auth/password/reset/", {"email": "nobody@example.com"}).status_code == 202
    assert len(mail.outbox) == 0  # no account enumeration, no email
    assert anon.post("/api/v1/auth/password/reset/", {"email": "DIANA@example.com"}).status_code == 202
    assert len(mail.outbox) == 1
    uid, token = re.search(r"uid=([^&\s]+)&token=(\S+)", mail.outbox[0].body).groups()
    bad = anon.post(
        "/api/v1/auth/password/reset/confirm/", {"uid": uid, "token": "bad", "new_password": "N3w-pass-789"}
    )
    assert bad.status_code == 400
    ok = anon.post("/api/v1/auth/password/reset/confirm/", {"uid": uid, "token": token, "new_password": "N3w-pass-789"})
    assert ok.status_code == 204
    # token is single-use
    again = anon.post(
        "/api/v1/auth/password/reset/confirm/", {"uid": uid, "token": token, "new_password": "Z3w-pass-789"}
    )
    assert again.status_code == 400
    assert anon.post("/api/v1/auth/login/", {"login": "diana", "password": "N3w-pass-789"}).status_code == 200


def test_password_reset_from_a_browser(anon, make_user, settings):
    from django.test import Client

    settings.PASSWORD_RESET_URL = "https://api.vyra.example/account/reset-password/"
    make_user("diana")
    login = anon.post("/api/v1/auth/login/", {"login": "diana", "password": "Str0ng-pass-123"}).json()["tokens"]
    anon.post("/api/v1/auth/password/reset/", {"email": "diana@example.com"})
    link = re.search(r"https://\S+", mail.outbox[0].body).group(0)
    assert link.startswith("https://api.vyra.example/account/reset-password/?uid=")
    query = link.split("?", 1)[1]
    uid, token = re.search(r"uid=([^&\s]+)&token=(\S+)", query).groups()
    browser = Client(enforce_csrf_checks=False)

    # Opening the link changes nothing; a mail scanner can't use it up.
    page = browser.get(f"/account/reset-password/?{query}")
    assert page.status_code == 200 and b"Choose a new password" in page.content
    assert b'name="token"' in page.content and b"script" not in page.content.lower()

    form = {"uid": uid, "token": token, "new_password": "N3w-pass-789", "again": "N3w-pass-788"}
    assert b"don&#x27;t match" in browser.post("/account/reset-password/", form).content
    weak = browser.post("/account/reset-password/", {**form, "new_password": "diana", "again": "diana"})
    assert weak.status_code == 400

    done = browser.post("/account/reset-password/", {**form, "again": "N3w-pass-789"})
    assert done.status_code == 200 and b"Your password is changed" in done.content
    assert SecurityEvent.objects.filter(event_type=SecurityEvent.Type.PASSWORD_RESET).count() == 1
    # Every device is signed out, the new password works, and the link can't be used again.
    old = APIClient()
    old.credentials(HTTP_AUTHORIZATION=f"Bearer {login['access']}")
    assert old.get("/api/v1/me/").status_code == 401
    assert anon.post("/api/v1/auth/login/", {"login": "diana", "password": "N3w-pass-789"}).status_code == 200
    assert browser.get(f"/account/reset-password/?{query}").status_code == 400
    assert browser.get("/account/reset-password/?uid=x&token=y").status_code == 400


def test_protected_endpoints_require_auth(anon):
    res = anon.get("/api/v1/me/")
    assert res.status_code == 401
    assert res.json()["error"]["code"] == "not_authenticated"
    assert "X-Request-ID" in res.headers
