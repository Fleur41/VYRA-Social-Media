import pytest
from django.core.cache import cache
from rest_framework.test import APIClient

from apps.accounts.models import LoginSession
from apps.accounts.tasks import purge_old_sessions
from apps.notifications.models import Device

pytestmark = pytest.mark.django_db
API = "/api/v1"
PASSWORD = "Str0ng-pass-123"


@pytest.fixture(autouse=True)
def _clear_cache():
    cache.clear()


def login(name, device):
    c = APIClient(HTTP_X_DEVICE_NAME=device, HTTP_X_PLATFORM="android", HTTP_X_APP_VERSION="1.4.0")
    tokens = c.post(f"{API}/auth/login/", {"login": name, "password": PASSWORD}, format="json").json()["tokens"]
    c.credentials(HTTP_AUTHORIZATION=f"Bearer {tokens['access']}")
    return c, tokens


def test_each_sign_in_is_listed_with_its_device(make_user):
    make_user("me_user")
    phone, _ = login("me_user", "Pixel 8")
    login("me_user", "Galaxy Tab")
    rows = phone.get(f"{API}/me/sessions/").json()
    assert {r["device_name"] for r in rows} == {"Pixel 8", "Galaxy Tab"}
    current = [r for r in rows if r["is_current"]]
    assert len(current) == 1 and current[0]["device_name"] == "Pixel 8"
    assert current[0]["platform"] == "android" and current[0]["app_version"] == "1.4.0"


def test_refresh_keeps_the_session_and_signing_one_device_out(make_user):
    make_user("me_user")
    phone, _ = login("me_user", "Pixel 8")
    tablet, tablet_tokens = login("me_user", "Galaxy Tab")
    refreshed = APIClient().post(f"{API}/auth/token/refresh/", {"refresh": tablet_tokens["refresh"]}, format="json")
    assert refreshed.status_code == 200
    assert LoginSession.objects.filter(revoked_at__isnull=True).count() == 2  # same session, not a new one
    Device.objects.create(
        user=LoginSession.objects.get(device_name="Galaxy Tab").user,
        session=LoginSession.objects.get(device_name="Galaxy Tab"),
        token="tablet-fcm",
    )

    tab_id = next(r["id"] for r in phone.get(f"{API}/me/sessions/").json() if r["device_name"] == "Galaxy Tab")
    assert phone.delete(f"{API}/me/sessions/{tab_id}/").status_code == 204
    assert tablet.get(f"{API}/me/").status_code == 401  # its access token stops working
    again = APIClient().post(f"{API}/auth/token/refresh/", {"refresh": refreshed.json()["refresh"]}, format="json")
    assert again.status_code == 401
    assert not Device.objects.filter(token="tablet-fcm").exists()
    assert phone.get(f"{API}/me/").status_code == 200
    assert [r["device_name"] for r in phone.get(f"{API}/me/sessions/").json()] == ["Pixel 8"]


def test_you_cannot_sign_out_someone_elses_device(make_user):
    make_user("me_user")
    make_user("other")
    _, _ = login("other", "Their phone")
    mine, _ = login("me_user", "Pixel 8")
    theirs = LoginSession.objects.get(device_name="Their phone")
    assert mine.delete(f"{API}/me/sessions/{theirs.pk}/").status_code == 404


def test_logout_and_logout_all_end_sessions(make_user):
    make_user("me_user")
    phone, phone_tokens = login("me_user", "Pixel 8")
    tablet, _ = login("me_user", "Galaxy Tab")
    phone.post(f"{API}/auth/logout/", {"refresh": phone_tokens["refresh"]}, format="json")
    assert phone.get(f"{API}/me/").status_code == 401
    assert [r["device_name"] for r in tablet.get(f"{API}/me/sessions/").json()] == ["Galaxy Tab"]
    tablet.post(f"{API}/auth/logout-all/")
    assert not LoginSession.objects.filter(revoked_at__isnull=True).exists()


def test_password_change_keeps_this_device_signed_in(make_user):
    make_user("me_user")
    phone, _ = login("me_user", "Pixel 8")
    login("me_user", "Galaxy Tab")
    res = phone.post(
        f"{API}/auth/password/change/",
        {"current_password": PASSWORD, "new_password": "An0ther-strong-pass"},
        format="json",
    )
    assert res.status_code == 200, res.content
    fresh = APIClient()
    fresh.credentials(HTTP_AUTHORIZATION=f"Bearer {res.json()['access']}")
    rows = fresh.get(f"{API}/me/sessions/").json()
    assert [(r["device_name"], r["is_current"]) for r in rows] == [("Pixel 8", True)]


def test_old_sessions_are_forgotten(make_user, settings):
    from datetime import timedelta

    from django.utils import timezone

    settings.SESSION_RETENTION_DAYS = 30
    make_user("me_user")
    login("me_user", "Old phone")
    login("me_user", "Pixel 8")
    LoginSession.objects.filter(device_name="Old phone").update(last_seen_at=timezone.now() - timedelta(days=31))
    assert purge_old_sessions() == 1
