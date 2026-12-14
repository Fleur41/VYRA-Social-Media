import base64
import hashlib
import hmac
from datetime import timedelta

import pytest
from django.test import override_settings
from django.utils import timezone

from apps.calls.models import CallSession
from apps.calls.services import expire_unanswered
from apps.notifications.push.base import FakePushProvider

pytestmark = pytest.mark.django_db


@pytest.fixture
def pair(make_user, client_for):
    a, b = make_user("a"), make_user("b")
    client_for(b).post("/api/v1/users/a/follow/")
    conv = client_for(a).post("/api/v1/conversations/direct/", {"username": "b"}).json()
    client_for(a).post(f"/api/v1/conversations/{conv['id']}/messages/", {"body": "hi"})
    return a, b, conv


def start(client, conv_id, kind="video"):
    return client.post(f"/api/v1/conversations/{conv_id}/calls/", {"kind": kind})


def test_one_to_one_call_lifecycle(pair, client_for):
    a, b, conv = pair
    res = start(client_for(a), conv["id"])
    assert res.status_code == 201, res.content
    call = res.json()
    assert call["status"] == "ringing"
    assert {p["user"]["username"]: p["state"] for p in call["participants"]} == {"a": "joined", "b": "invited"}
    assert start(client_for(b), conv["id"]).status_code == 409  # one live call per chat

    call = client_for(b).post(f"/api/v1/calls/{call['id']}/accept/").json()
    assert call["status"] == "active" and call["answered_at"]
    call = client_for(a).post(f"/api/v1/calls/{call['id']}/leave/").json()
    assert call["status"] == "ended" and call["duration_seconds"] is not None
    assert [c["id"] for c in client_for(b).get("/api/v1/calls/").json()["results"]] == [call["id"]]
    assert start(client_for(b), conv["id"], "audio").status_code == 201  # chat is free again


def test_decline_and_cancel(pair, client_for):
    a, b, conv = pair
    call = start(client_for(a), conv["id"]).json()
    assert client_for(b).post(f"/api/v1/calls/{call['id']}/decline/").json()["status"] == "declined"
    call = start(client_for(a), conv["id"]).json()
    assert client_for(a).post(f"/api/v1/calls/{call['id']}/leave/").json()["status"] == "missed"
    assert client_for(b).post(f"/api/v1/calls/{call['id']}/accept/").status_code == 409


def test_unanswered_calls_expire(pair, client_for):
    a, _b, conv = pair
    call = start(client_for(a), conv["id"]).json()
    assert expire_unanswered() == 0
    CallSession.objects.filter(pk=call["id"]).update(created_at=timezone.now() - timedelta(minutes=2))
    assert expire_unanswered() == 1
    assert client_for(a).get(f"/api/v1/calls/{call['id']}/").json()["status"] == "missed"


def test_cannot_call_from_request_or_blocked_or_outside(make_user, client_for, pair):
    a, b, conv = pair
    stranger, outsider = make_user("stranger"), make_user("outsider")
    req = client_for(stranger).post("/api/v1/conversations/direct/", {"username": "a"}).json()
    client_for(stranger).post(f"/api/v1/conversations/{req['id']}/messages/", {"body": "hey"})
    assert start(client_for(stranger), req["id"]).status_code == 403  # a never accepted
    assert start(client_for(a), req["id"]).status_code == 403  # a hasn't accepted either
    assert start(client_for(outsider), conv["id"]).status_code == 404
    call = start(client_for(a), conv["id"]).json()
    assert client_for(outsider).get(f"/api/v1/calls/{call['id']}/").status_code == 404
    client_for(a).post(f"/api/v1/calls/{call['id']}/leave/")
    client_for(b).post("/api/v1/users/a/block/")
    assert start(client_for(a), conv["id"]).status_code == 403


def test_group_call(make_user, client_for):
    admin, b, c = make_user("admin"), make_user("b"), make_user("c")
    for u in (b, c):
        client_for(u).post("/api/v1/users/admin/follow/")
    group = client_for(admin).post("/api/v1/conversations/group/", {"title": "Devs", "usernames": ["b", "c"]}).json()
    call = start(client_for(admin), group["id"], "audio").json()
    assert len(call["participants"]) == 3
    client_for(b).post(f"/api/v1/calls/{call['id']}/accept/")
    client_for(c).post(f"/api/v1/calls/{call['id']}/decline/")
    call = client_for(admin).post(f"/api/v1/calls/{call['id']}/leave/").json()
    assert call["status"] == "ended"  # only b left


def test_incoming_call_push(pair, client_for, django_capture_on_commit_callbacks):
    FakePushProvider.outbox.clear()
    a, b, conv = pair
    client_for(b).post("/api/v1/devices/", {"token": "tok-b"})
    with django_capture_on_commit_callbacks(execute=True):
        start(client_for(a), conv["id"], "audio")
    assert [m.body for _, m in FakePushProvider.outbox] == ["Incoming voice call from @a"]
    ((_, message),) = FakePushProvider.outbox
    assert message.data["kind"] == "audio" and message.data["actor"] == "a" and message.data["type"] == "call"
    assert message.ttl_seconds == 45 and message.data_only


def _stopped(outbox):
    return sorted(token for token, m in outbox if m.data["type"] == "call_ringing_stopped")


def test_phones_stop_ringing_when_nobody_answered(pair, client_for, django_capture_on_commit_callbacks):
    a, b, conv = pair
    client_for(b).post("/api/v1/devices/", {"token": "tok-b"})
    client_for(b).post("/api/v1/devices/", {"token": "web-b", "platform": "web"})
    client_for(a).post("/api/v1/devices/", {"token": "tok-a"})
    with django_capture_on_commit_callbacks(execute=True):
        call = start(client_for(a), conv["id"], "audio").json()
    FakePushProvider.outbox.clear()
    with django_capture_on_commit_callbacks(execute=True):
        client_for(a).post(f"/api/v1/calls/{call['id']}/leave/")
    # Only b's Android phone: the caller isn't ringing, and a browser would show it.
    assert _stopped(FakePushProvider.outbox) == ["tok-b"]
    assert all(m.data_only for _, m in FakePushProvider.outbox)


def test_answering_a_group_call_stops_only_your_own_phones(make_user, client_for, django_capture_on_commit_callbacks):
    admin, b, c = make_user("admin"), make_user("b"), make_user("c")
    for u in (b, c):
        client_for(u).post("/api/v1/users/admin/follow/")
        client_for(u).post("/api/v1/devices/", {"token": f"tok-{u.username}"})
    group = client_for(admin).post("/api/v1/conversations/group/", {"title": "Devs", "usernames": ["b", "c"]}).json()
    call = start(client_for(admin), group["id"], "audio").json()
    FakePushProvider.outbox.clear()
    with django_capture_on_commit_callbacks(execute=True):
        client_for(b).post(f"/api/v1/calls/{call['id']}/accept/")
    assert _stopped(FakePushProvider.outbox) == ["tok-b"]  # c's phone keeps ringing


@override_settings(TURN_URLS=["turn:turn.vyra.test:3478"], TURN_SECRET="s3cret", TURN_CREDENTIAL_TTL_SECONDS=600)
def test_ice_servers_with_turn(make_user, client_for):
    user = make_user()
    data = client_for(user).get("/api/v1/calls/ice-servers/").json()
    assert data["turn_configured"] is True and data["ttl_seconds"] == 600
    turn = data["ice_servers"][-1]
    expiry, uid = turn["username"].split(":")
    assert uid == str(user.pk) and int(expiry) > timezone.now().timestamp()
    expected = base64.b64encode(hmac.new(b"s3cret", turn["username"].encode(), hashlib.sha1).digest()).decode()
    assert turn["credential"] == expected


@override_settings(TURN_URLS=[], TURN_SECRET="")
def test_ice_servers_without_turn_says_so(make_user, client_for):
    data = client_for(make_user()).get("/api/v1/calls/ice-servers/").json()
    assert data["turn_configured"] is False
    assert all("credential" not in s for s in data["ice_servers"])
