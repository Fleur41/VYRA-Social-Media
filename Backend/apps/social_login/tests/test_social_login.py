import hashlib
import time

import jwt
import pytest
from cryptography.hazmat.primitives.asymmetric import rsa

from apps.accounts.models import SecurityEvent
from apps.social_login import providers
from apps.social_login.models import SocialIdentity

pytestmark = pytest.mark.django_db
API = "/api/v1"
KEY = rsa.generate_private_key(public_exponent=65537, key_size=2048)
OTHER_KEY = rsa.generate_private_key(public_exponent=65537, key_size=2048)
ISS = {"google": "https://accounts.google.com", "apple": "https://appleid.apple.com"}


@pytest.fixture(autouse=True)
def configured(settings, monkeypatch):
    settings.GOOGLE_OAUTH_CLIENT_IDS = ["vyra-android.apps.googleusercontent.com"]
    settings.APPLE_CLIENT_IDS = ["app.vyra"]
    monkeypatch.setattr(providers, "signing_key", lambda provider, token: KEY.public_key())


def id_token(provider="google", sub="g-123", email="new.person@gmail.com", key=KEY, **claims):
    now = int(time.time())
    aud = "vyra-android.apps.googleusercontent.com" if provider == "google" else "app.vyra"
    payload = {"iss": ISS[provider], "aud": aud, "sub": sub, "iat": now, "exp": now + 600, "email": email}
    payload.setdefault("email_verified", True)
    payload.update(claims)
    return jwt.encode(payload, key, algorithm="RS256")


SIGNUP = {"username": "new.person", "birth_date": "1995-05-05", "accept_terms": True}


def test_first_sign_in_asks_for_signup_details_then_creates_a_passwordless_account(anon):
    res = anon.post(f"{API}/auth/social/google/", {"id_token": id_token()}, format="json")
    assert res.status_code == 400
    err = res.json()["error"]
    assert err["code"] == "signup_required"
    assert err["details"]["suggested_username"] == "new.person"
    assert set(err["details"]["missing"]) == {"username", "birth_date", "accept_terms"}

    res = anon.post(f"{API}/auth/social/google/", {"id_token": id_token(), **SIGNUP}, format="json")
    assert res.status_code == 201, res.content
    body = res.json()
    assert body["tokens"]["access"] and body["user"]["email_verified"] is True
    assert body["user"]["has_password"] is False
    link = SocialIdentity.objects.get()
    assert (link.provider, link.subject, link.user.username) == ("google", "g-123", "new.person")

    # Next time the same Google account signs straight in.
    res = anon.post(f"{API}/auth/social/google/", {"id_token": id_token()}, format="json")
    assert res.status_code == 200 and res.json()["user"]["username"] == "new.person"

    # Sign-up and sign-in each count once in the daily totals (the failed attempt doesn't).
    from apps.analytics.counters import flush
    from apps.analytics.models import DailyMetric

    flush()
    totals = {r.dimension: r.value for r in DailyMetric.objects.filter(metric="social_sign_ins")}
    assert totals == {"": 2, "google": 2}


def test_an_existing_email_is_never_linked_automatically(anon, make_user):
    owner = make_user("owner")
    res = anon.post(f"{API}/auth/social/google/", {"id_token": id_token(email=owner.email), **SIGNUP}, format="json")
    assert res.status_code == 409 and res.json()["error"]["code"] == "account_exists"
    assert not SocialIdentity.objects.exists()


@pytest.mark.parametrize(
    "token",
    [
        lambda: id_token(key=OTHER_KEY),  # forged signature
        lambda: id_token(aud="someone-elses-app"),
        lambda: id_token(iss="https://evil.example"),
        lambda: id_token(exp=int(time.time()) - 3600),
        lambda: "not-a-jwt",
    ],
)
def test_bad_tokens_are_rejected(anon, token):
    res = anon.post(f"{API}/auth/social/google/", {"id_token": token(), **SIGNUP}, format="json")
    assert res.status_code == 401 and res.json()["error"]["code"] == "invalid_token"
    assert not SocialIdentity.objects.exists()


def test_nonce_must_match_and_apple_uses_a_hashed_nonce(anon):
    hashed = hashlib.sha256(b"raw-nonce").hexdigest()
    bad = anon.post(
        f"{API}/auth/social/apple/",
        {"id_token": id_token("apple", sub="a-1", nonce=hashed), "nonce": "other", **SIGNUP},
        format="json",
    )
    assert bad.status_code == 401
    # A nonce in the token but none sent is refused too.
    assert (
        anon.post(
            f"{API}/auth/social/apple/",
            {"id_token": id_token("apple", sub="a-1", nonce=hashed), **SIGNUP},
            format="json",
        ).status_code
        == 401
    )
    ok = anon.post(
        f"{API}/auth/social/apple/",
        {"id_token": id_token("apple", sub="a-1", nonce=hashed, email_verified="true"), "nonce": "raw-nonce", **SIGNUP},
        format="json",
    )
    assert ok.status_code == 201, ok.content


def test_unconfigured_provider_is_an_honest_503(anon, settings):
    settings.APPLE_CLIENT_IDS = []
    assert anon.get(f"{API}/auth/social/providers/").json() == {"google": True, "apple": False}
    res = anon.post(f"{API}/auth/social/apple/", {"id_token": id_token("apple")}, format="json")
    assert res.status_code == 503 and res.json()["error"]["code"] == "provider_unavailable"
    assert anon.post(f"{API}/auth/social/facebook/", {"id_token": "x"}, format="json").status_code == 404


def test_two_factor_and_suspension_still_apply(anon, make_user):
    from apps.moderation.models import ModerationAction
    from apps.moderation.services import _suspend
    from apps.twofactor.models import TwoFactorDevice

    user = make_user("guarded")
    SocialIdentity.objects.create(user=user, provider="google", subject="g-9", email=user.email)
    TwoFactorDevice.objects.create(user=user, secret_encrypted="x", confirmed_at="2026-01-01T00:00:00Z")
    res = anon.post(f"{API}/auth/social/google/", {"id_token": id_token(sub="g-9")}, format="json")
    assert res.status_code == 401 and res.json()["error"]["code"] == "two_factor_required"
    assert "tokens" not in res.json()

    TwoFactorDevice.objects.filter(user=user).delete()
    ModerationAction.objects.create(kind="suspend", target_user=user, reason="spam")
    _suspend(user)
    res = anon.post(f"{API}/auth/social/google/", {"id_token": id_token(sub="g-9")}, format="json")
    assert res.status_code == 403 and res.json()["error"]["code"] == "account_suspended"
    # without a password, the token is how they see why and appeal
    token = res.json()["error"]["details"]["suspension_token"]
    seen = anon.post(f"{API}/moderation/suspension/", {"token": token}, format="json")
    assert seen.status_code == 200 and seen.json()["action"]["reason"] == "spam"
    appeal = {"token": token, "message": "This wasn't me"}
    assert anon.post(f"{API}/moderation/suspension/appeal/", appeal, format="json").status_code == 201


def test_link_unlink_and_set_a_first_password(anon, make_user, client_for):
    me = make_user("linker")
    c = client_for(me)
    res = c.post(
        f"{API}/me/social-accounts/google/", {"id_token": id_token(sub="g-l", email="x@gmail.com")}, format="json"
    )
    assert res.status_code == 201
    assert [link["provider"] for link in c.get(f"{API}/me/social-accounts/").json()] == ["google"]
    assert SecurityEvent.objects.filter(user=me, event_type="social_linked").exists()

    # The same Google account can't be linked to a second VYRA account.
    other = client_for(make_user("other"))
    assert (
        other.post(f"{API}/me/social-accounts/google/", {"id_token": id_token(sub="g-l")}, format="json").status_code
        == 409
    )

    assert c.delete(f"{API}/me/social-accounts/google/").status_code == 204
    assert c.delete(f"{API}/me/social-accounts/google/").status_code == 404

    # A Google-only account can't unlink its only sign-in method until it sets a password.
    created = anon.post(f"{API}/auth/social/google/", {"id_token": id_token(sub="g-only")} | SIGNUP, format="json")
    access = created.json()["tokens"]["access"]
    anon.credentials(HTTP_AUTHORIZATION=f"Bearer {access}")
    res = anon.delete(f"{API}/me/social-accounts/google/")
    assert res.status_code == 409 and res.json()["error"]["code"] == "last_sign_in_method"
    res = anon.post(f"{API}/auth/password/change/", {"new_password": "A-new-Str0ng-pass"}, format="json")
    assert res.status_code == 200, res.content
    anon.credentials(HTTP_AUTHORIZATION=f"Bearer {res.json()['access']}")
    assert anon.delete(f"{API}/me/social-accounts/google/").status_code == 204


def test_password_change_still_needs_the_current_password_when_there_is_one(make_user, client_for):
    me = make_user("haspw")
    res = client_for(me).post(f"{API}/auth/password/change/", {"new_password": "A-new-Str0ng-pass"}, format="json")
    assert res.status_code == 400 and "current_password" in res.json()["error"]["details"]
