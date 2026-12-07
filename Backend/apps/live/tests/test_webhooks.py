import base64
import hashlib
import json
import time

import jwt
import pytest

from apps.live.models import LiveSession
from apps.live.providers.fake import FakeLiveProvider
from apps.live.providers.livekit import LiveKitProvider

pytestmark = pytest.mark.django_db
API = "/api/v1"
URL = f"{API}/live/webhooks/livekit/"
KEY, SECRET = "key", "s" * 32


@pytest.fixture(autouse=True)
def livekit(settings, monkeypatch):
    """Real token and signature code; room calls are recorded instead of sent."""
    settings.LIVE_PROVIDER, settings.LIVEKIT_URL = "livekit", "wss://live.example.com"
    settings.LIVEKIT_API_KEY, settings.LIVEKIT_API_SECRET = KEY, SECRET
    monkeypatch.setattr("apps.live.events.send_to_users", lambda *a: None)
    calls = []
    monkeypatch.setattr(LiveKitProvider, "end_room", lambda self, room: calls.append(("end", room)) or True)
    monkeypatch.setattr(
        LiveKitProvider, "remove_participant", lambda self, room, who: calls.append(("remove", room, str(who))) or True
    )
    return calls


@pytest.fixture
def live(make_user, client_for):
    host, fan = make_user("host"), make_user("fan")
    sid = client_for(host).post(f"{API}/lives/", {"title": "Real"}, format="json").json()["id"]
    assert client_for(host).post(f"{API}/lives/{sid}/start/").status_code == 200
    assert client_for(fan).post(f"{API}/lives/{sid}/join/").status_code == 200
    return LiveSession.objects.get(pk=sid), host, fan


def send(anon, room, identity, *, event="participant_joined", secret=SECRET, issuer=KEY, tamper=False, ttl=60):
    body = json.dumps({"event": event, "room": {"name": room}, "participant": {"identity": str(identity)}}).encode()
    digest = base64.b64encode(hashlib.sha256(body).digest()).decode()
    token = jwt.encode({"iss": issuer, "exp": int(time.time()) + ttl, "sha256": digest}, secret, algorithm="HS256")
    body = body + b" " if tamper else body
    return anon.post(URL, data=body, content_type="application/webhook+json", HTTP_AUTHORIZATION=token)


def test_host_and_allowed_viewers_stay(anon, live, livekit):
    session, host, fan = live
    for user in (host, fan):
        assert send(anon, session.room_name, user.pk).status_code == 204
    assert livekit == []


def test_removed_viewer_reusing_a_token_is_disconnected(anon, live, livekit, client_for):
    session, host, fan = live
    client_for(host).post(f"{API}/lives/{session.pk}/viewers/fan/remove/")
    assert send(anon, session.room_name, fan.pk).status_code == 204
    assert livekit == [("remove", session.room_name, str(fan.pk))]


def test_blocked_and_unknown_people_are_disconnected(anon, live, livekit, client_for):
    session, host, fan = live
    client_for(host).post(f"{API}/users/fan/block/")
    send(anon, session.room_name, fan.pk)
    send(anon, session.room_name, "not-a-user")
    assert [c[2] for c in livekit] == [str(fan.pk), "not-a-user"]


def test_an_ended_live_cannot_be_restarted_with_an_old_token(anon, live, livekit, client_for):
    session, host, _ = live
    client_for(host).post(f"{API}/lives/{session.pk}/end/")
    assert send(anon, session.room_name, host.pk).status_code == 204
    assert livekit == [("end", session.room_name)]


def test_other_rooms_and_events_are_ignored(anon, live, livekit):
    session, host, _ = live
    assert send(anon, "someone-elses-room", host.pk).status_code == 204
    assert send(anon, session.room_name, "x", event="participant_left").status_code == 204
    assert livekit == []


@pytest.mark.parametrize("bad", [{"secret": "x" * 32}, {"issuer": "other"}, {"tamper": True}, {"ttl": -60}])
def test_unsigned_or_changed_events_are_refused(anon, live, livekit, bad):
    session, _, _ = live
    assert send(anon, session.room_name, "x", **bad).status_code == 403
    assert livekit == []


def test_failed_disconnect_asks_livekit_to_retry(anon, live, monkeypatch):
    monkeypatch.setattr(LiveKitProvider, "remove_participant", lambda *a: False)
    assert send(anon, live[0].room_name, "x").status_code == 503


def test_webhook_is_off_without_livekit(anon, live, settings):
    settings.LIVE_PROVIDER = "fake"
    assert send(anon, live[0].room_name, "x").status_code == 404


def test_deleting_the_hosts_account_closes_the_room(live, settings, django_capture_on_commit_callbacks):
    from apps.accounts.services import delete_account

    settings.LIVE_PROVIDER = "fake"
    FakeLiveProvider.calls.clear()
    session, host, _ = live
    with django_capture_on_commit_callbacks(execute=True):
        delete_account(host)
    assert ("end", session.room_name) in FakeLiveProvider.calls


def test_room_calls_can_use_an_internal_address(settings):
    assert LiveKitProvider()._api_url() == "https://live.example.com"
    settings.LIVEKIT_API_URL = "http://livekit:7880/"
    assert LiveKitProvider()._api_url() == "http://livekit:7880"
    assert LiveKitProvider().join_credentials("r", "u", "u", can_publish=False).url == "wss://live.example.com"
