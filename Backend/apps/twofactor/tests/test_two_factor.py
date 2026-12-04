"""Two-factor authentication: TOTP, sign-in, staff enforcement in the API and the admin, admin network allowlist."""

import pytest
from django.core.cache import cache
from django.test import Client, RequestFactory
from rest_framework.test import APIClient
from rest_framework_simplejwt.tokens import AccessToken

from apps.accounts.models import SecurityEvent
from apps.twofactor import crypto, totp
from apps.twofactor.models import RecoveryCode, TwoFactorDevice
from common.net import client_ip

API = "/api/v1"
PASSWORD = "Str0ng-pass-123"


@pytest.fixture(autouse=True)
def _clear_cache():
    cache.clear()  # wrong-code counters and throttles
    yield
    cache.clear()


def now_code(secret, ahead=0):
    return totp.code_at(secret, totp.current_step() + ahead)


def enable(client, password=PASSWORD):
    """Turn 2FA on through the API. Returns (secret, recovery codes, confirm response)."""
    setup = client.post(f"{API}/me/2fa/setup/", {"password": password}, format="json")
    assert setup.status_code == 200, setup.content
    secret = setup.json()["secret"]
    res = client.post(f"{API}/me/2fa/confirm/", {"code": now_code(secret)}, format="json")
    assert res.status_code == 200, res.content
    return secret, res.json()["recovery_codes"], res


def make_staff(make_user, username, **flags):
    user = make_user(username)
    for key, value in {"is_staff": True, **flags}.items():
        setattr(user, key, value)
    user.save()
    return user


def login(username, password=PASSWORD):
    return APIClient().post(f"{API}/auth/login/", {"login": username, "password": password}, format="json")


# ---------------------------------------------------------------------------
# TOTP and storage
# ---------------------------------------------------------------------------
def test_totp_matches_the_rfc_6238_test_vector():
    import base64

    secret = base64.b32encode(b"12345678901234567890").decode()
    assert totp.code_at(secret, 59 // 30, digits=8) == "94287082"
    assert totp.code_at(secret, 1111111109 // 30, digits=8) == "07081804"


def test_codes_are_accepted_once_and_only_near_now():
    secret = totp.new_secret()
    step = totp.current_step()
    assert totp.match(secret, now_code(secret)) == step
    assert totp.match(secret, now_code(secret, ahead=-1)) == step - 1  # 30 s of clock drift
    assert totp.match(secret, now_code(secret, ahead=3)) is None
    assert totp.match(secret, now_code(secret), after_step=step) is None  # replay
    assert totp.match(secret, "12345") is None


def test_secret_is_encrypted_at_rest(make_user, client_for):
    user = make_user("staffer")
    secret, _, _ = enable(client_for(user))
    stored = TwoFactorDevice.objects.get(user=user).secret_encrypted
    assert secret not in stored and crypto.decrypt(stored) == secret
    assert all(len(rc.code_hash) == 64 for rc in RecoveryCode.objects.filter(user=user))


# ---------------------------------------------------------------------------
# Turning it on and off
# ---------------------------------------------------------------------------
def test_setup_needs_the_password_and_a_correct_first_code(make_user, client_for):
    user = make_user("staffer")
    c = client_for(user)
    assert c.post(f"{API}/me/2fa/setup/", {"password": "wrong"}, format="json").status_code == 400
    setup = c.post(f"{API}/me/2fa/setup/", {"password": PASSWORD}, format="json").json()
    assert setup["otpauth_uri"].startswith("otpauth://totp/VYRA:staffer?secret=")
    assert c.post(f"{API}/me/2fa/confirm/", {"code": "000000"}, format="json").status_code == 400
    assert c.get(f"{API}/me/2fa/").json()["enabled"] is False
    res = c.post(f"{API}/me/2fa/confirm/", {"code": now_code(setup["secret"])}, format="json")
    body = res.json()
    assert len(body["recovery_codes"]) == 10 and AccessToken(body["access"])["mfa"] is True
    status = c.get(f"{API}/me/2fa/").json()
    assert status["enabled"] is True and status["recovery_codes_left"] == 10 and status["required"] is False
    assert c.post(f"{API}/me/2fa/setup/", {"password": PASSWORD}, format="json").status_code == 409
    assert SecurityEvent.objects.filter(user=user, event_type="two_factor_enabled").exists()


def test_disable_needs_password_and_code(make_user, client_for):
    user = make_user("staffer")
    c = client_for(user)
    secret, _, _ = enable(c)
    bad = c.post(f"{API}/me/2fa/disable/", {"password": PASSWORD, "code": "000000"}, format="json")
    assert bad.status_code == 400
    ok = c.post(f"{API}/me/2fa/disable/", {"password": PASSWORD, "code": now_code(secret, ahead=1)}, format="json")
    assert ok.status_code == 204
    assert not TwoFactorDevice.objects.filter(user=user).exists() and not RecoveryCode.objects.filter(user=user)
    assert login("staffer").status_code == 200  # plain sign-in again


def test_new_recovery_codes_need_an_authenticator_code(make_user, client_for):
    user = make_user("staffer")
    c = client_for(user)
    secret, codes, _ = enable(c)
    assert c.post(f"{API}/me/2fa/recovery-codes/", {"code": codes[0]}, format="json").status_code == 400
    res = c.post(f"{API}/me/2fa/recovery-codes/", {"code": now_code(secret, ahead=1)}, format="json")
    fresh = res.json()["recovery_codes"]
    assert len(fresh) == 10 and not set(fresh) & set(codes)


# ---------------------------------------------------------------------------
# Signing in
# ---------------------------------------------------------------------------
def test_sign_in_asks_for_a_code_then_issues_two_factor_tokens(make_user, client_for):
    make_user("staffer")
    from apps.accounts.models import User

    user = User.objects.get(username="staffer")
    secret, _, _ = enable(client_for(user))

    first = login("staffer")
    assert first.status_code == 401
    err = first.json()["error"]
    assert err["code"] == "two_factor_required" and "tokens" not in first.json()
    challenge = err["details"]["challenge"]

    wrong = APIClient().post(f"{API}/auth/2fa/verify/", {"challenge": challenge, "code": "000000"}, format="json")
    assert wrong.status_code == 400
    assert SecurityEvent.objects.filter(user=user, event_type="two_factor_failed").count() == 1

    code = now_code(secret, ahead=1)  # the setup code's step is already used
    ok = APIClient().post(f"{API}/auth/2fa/verify/", {"challenge": challenge, "code": code}, format="json")
    assert ok.status_code == 200, ok.content
    assert AccessToken(ok.json()["tokens"]["access"])["mfa"] is True
    replay = APIClient().post(f"{API}/auth/2fa/verify/", {"challenge": challenge, "code": code}, format="json")
    assert replay.status_code == 400  # same code twice

    # Refreshing keeps the two-factor mark.
    refreshed = APIClient().post(
        f"{API}/auth/token/refresh/", {"refresh": ok.json()["tokens"]["refresh"]}, format="json"
    )
    assert AccessToken(refreshed.json()["access"])["mfa"] is True


def test_recovery_codes_work_once(make_user, client_for):
    user = make_user("staffer")
    _, codes, _ = enable(client_for(user))
    challenge = login("staffer").json()["error"]["details"]["challenge"]
    verify = lambda code: APIClient().post(  # noqa: E731
        f"{API}/auth/2fa/verify/", {"challenge": challenge, "code": code}, format="json"
    )
    assert verify(codes[0].upper().replace("-", " ")).status_code == 200  # forgiving about format
    assert verify(codes[0]).status_code == 400
    assert SecurityEvent.objects.filter(user=user, event_type="two_factor_recovery_used").count() == 1


def test_bad_or_stale_challenges_are_refused(make_user, client_for):
    user = make_user("staffer")
    secret, _, _ = enable(client_for(user))
    challenge = login("staffer").json()["error"]["details"]["challenge"]
    code = now_code(secret, ahead=1)
    garbage = APIClient().post(f"{API}/auth/2fa/verify/", {"challenge": "nope", "code": code}, format="json")
    assert garbage.json()["error"]["code"] == "challenge_expired"
    client_for(user).post(f"{API}/auth/logout-all/")  # bumps the session version
    stale = APIClient().post(f"{API}/auth/2fa/verify/", {"challenge": challenge, "code": code}, format="json")
    assert stale.status_code == 400


def test_too_many_wrong_codes_lock_the_code_step(make_user, client_for, settings):
    settings.TWO_FACTOR_MAX_ATTEMPTS = 3
    user = make_user("staffer")
    secret, _, _ = enable(client_for(user))
    challenge = login("staffer").json()["error"]["details"]["challenge"]
    for _ in range(3):
        APIClient().post(f"{API}/auth/2fa/verify/", {"challenge": challenge, "code": "000000"}, format="json")
    right = now_code(secret, ahead=1)
    res = APIClient().post(f"{API}/auth/2fa/verify/", {"challenge": challenge, "code": right}, format="json")
    assert res.status_code == 429


# ---------------------------------------------------------------------------
# Staff enforcement in the API
# ---------------------------------------------------------------------------
def test_moderators_need_a_two_factor_sign_in(make_user, client_for, settings):
    mod = make_staff(make_user, "mod")
    plain = client_for(mod, mfa=False).get(f"{API}/moderation/queue/")
    assert plain.status_code == 403 and plain.json()["error"]["code"] == "two_factor_required"
    assert client_for(mod, mfa=True).get(f"{API}/moderation/queue/").status_code == 200
    settings.STAFF_REQUIRE_2FA = False
    assert client_for(mod, mfa=False).get(f"{API}/moderation/queue/").status_code == 200
    assert client_for(make_user("someone")).get(f"{API}/moderation/queue/").status_code == 403


def test_staff_status_says_it_is_required(make_user, client_for):
    assert client_for(make_staff(make_user, "mod")).get(f"{API}/me/2fa/").json()["required"] is True


def test_turning_it_on_upgrades_this_device_and_password_change_keeps_it(make_user, client_for):
    mod = make_staff(make_user, "mod")
    c = client_for(mod, mfa=False)
    _, _, res = enable(c)
    upgraded = APIClient()
    upgraded.credentials(HTTP_AUTHORIZATION=f"Bearer {res.json()['access']}")
    assert upgraded.get(f"{API}/moderation/queue/").status_code == 200
    changed = upgraded.post(
        f"{API}/auth/password/change/",
        {"current_password": PASSWORD, "new_password": "An0ther-strong-pass"},
        format="json",
    )
    assert changed.status_code == 200, changed.content
    assert AccessToken(changed.json()["access"])["mfa"] is True


# ---------------------------------------------------------------------------
# The admin
# ---------------------------------------------------------------------------
def admin_client(user):
    c = Client(HTTP_HOST="localhost")
    c.force_login(user)
    return c


def test_admin_sends_staff_through_setup_then_lets_them_in(make_user):
    staff = make_staff(make_user, "boss", is_superuser=True)
    c = admin_client(staff)
    res = c.get("/admin/")
    assert res.status_code == 302 and res["Location"].startswith("/admin/2fa/?next=")
    page = c.get("/admin/2fa/")
    assert page.status_code == 200 and b"Set up two-factor" in page.content
    secret = crypto.decrypt(TwoFactorDevice.objects.get(user=staff).secret_encrypted)
    assert c.get("/admin/2fa/").status_code == 200
    assert crypto.decrypt(TwoFactorDevice.objects.get(user=staff).secret_encrypted) == secret  # stable on reload
    assert c.post("/admin/2fa/", {"code": "000000"}).status_code == 400
    done = c.post("/admin/2fa/", {"code": now_code(secret), "next": "/admin/"})
    assert done.status_code == 200 and b"recovery codes" in done.content.lower()
    assert c.get("/admin/").status_code == 200


def test_admin_asks_returning_staff_for_a_code(make_user, client_for):
    staff = make_staff(make_user, "boss", is_superuser=True)
    secret, _, _ = enable(client_for(staff))
    c = admin_client(staff)
    assert c.get("/admin/").status_code == 302
    assert b"Enter your code" in c.get("/admin/2fa/").content
    res = c.post("/admin/2fa/", {"code": now_code(secret, ahead=1), "next": "https://evil.example/"})
    assert res.status_code == 302 and res["Location"] == "/admin/"  # no open redirect
    assert c.get("/admin/").status_code == 200


def test_admin_network_allowlist(make_user, settings):
    settings.STAFF_REQUIRE_2FA = False
    settings.ADMIN_ALLOWED_NETWORKS = ["10.0.0.0/8"]
    staff = make_staff(make_user, "boss", is_superuser=True)
    c = admin_client(staff)
    assert c.get("/admin/", REMOTE_ADDR="203.0.113.9").status_code == 404
    assert c.get("/admin/", REMOTE_ADDR="10.1.2.3").status_code == 200
    # A forged header doesn't help without a trusted proxy.
    assert c.get("/admin/", REMOTE_ADDR="203.0.113.9", HTTP_X_FORWARDED_FOR="10.1.2.3").status_code == 404
    assert Client().get("/api/v1/health/live/", REMOTE_ADDR="203.0.113.9").status_code == 200  # API unaffected


def test_client_ip_trusts_forwarded_for_only_behind_our_proxies(settings):
    rf = RequestFactory()
    req = rf.get("/", REMOTE_ADDR="10.0.0.5", HTTP_X_FORWARDED_FOR="6.6.6.6, 198.51.100.7")
    settings.TRUSTED_PROXY_COUNT = 0
    assert client_ip(req) == "10.0.0.5"
    settings.TRUSTED_PROXY_COUNT = 1
    assert client_ip(req) == "198.51.100.7"  # what our load balancer saw, not the forged first entry
