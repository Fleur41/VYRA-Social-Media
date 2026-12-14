import json

import httpx
import pytest
from django.core.exceptions import ImproperlyConfigured
from django.test import override_settings

from apps.notifications.models import Device
from apps.notifications.push import PushMessage, get_provider
from apps.notifications.push.base import FakePushProvider
from apps.notifications.push.fcm import FCMProvider

pytestmark = pytest.mark.django_db


@pytest.fixture(autouse=True)
def outbox():
    FakePushProvider.outbox.clear()
    return FakePushProvider.outbox


def register(client, token):
    res = client.post("/api/v1/devices/", {"token": token, "platform": "android"})
    assert res.status_code == 201, res.content
    return res.json()


def dm_message(client_for, sender, recipient, body, django_capture_on_commit_callbacks):
    conv = client_for(sender).post("/api/v1/conversations/direct/", {"username": recipient.username}).json()
    with django_capture_on_commit_callbacks(execute=True):
        res = client_for(sender).post(f"/api/v1/conversations/{conv['id']}/messages/", {"body": body})
    assert res.status_code == 201
    return conv


def test_message_push_never_contains_message_text(make_user, client_for, outbox, django_capture_on_commit_callbacks):
    a, b = make_user("a"), make_user("b")
    client_for(b).post("/api/v1/users/a/follow/")
    register(client_for(b), "tok-b")
    conv = dm_message(client_for, a, b, "my secret plans", django_capture_on_commit_callbacks)
    assert len(outbox) == 1
    token, msg = outbox[0]
    assert token == "tok-b"
    assert msg.body == "New message from @a"
    assert "secret" not in json.dumps([msg.title, msg.body, msg.data])
    assert msg.data["conversation_id"] == conv["id"] and msg.collapse_key == f"conv-{conv['id']}"


def test_request_push_and_sender_not_notified(make_user, client_for, outbox, django_capture_on_commit_callbacks):
    a, b = make_user("a"), make_user("b")
    register(client_for(a), "tok-a")
    register(client_for(b), "tok-b")
    dm_message(client_for, a, b, "hi", django_capture_on_commit_callbacks)
    assert [(t, m.data["type"]) for t, m in outbox] == [("tok-b", "message_request")]


def test_muted_or_opted_out_gets_no_push(make_user, client_for, outbox, django_capture_on_commit_callbacks):
    a, b, c = make_user("a"), make_user("b"), make_user("c")
    for u in (b, c):
        client_for(u).post("/api/v1/users/a/follow/")
    register(client_for(b), "tok-b")
    register(client_for(c), "tok-c")
    conv = dm_message(client_for, a, b, "1", django_capture_on_commit_callbacks)
    outbox.clear()
    client_for(b).post(f"/api/v1/conversations/{conv['id']}/mute/")
    with django_capture_on_commit_callbacks(execute=True):
        client_for(a).post(f"/api/v1/conversations/{conv['id']}/messages/", {"body": "2"})
    assert outbox == []
    client_for(c).patch("/api/v1/me/settings/", {"notify_messages": False}, format="json")
    dm_message(client_for, a, c, "3", django_capture_on_commit_callbacks)
    assert outbox == []


def test_social_notification_push(make_user, client_for, outbox, django_capture_on_commit_callbacks):
    a, b = make_user("a"), make_user("b")
    register(client_for(b), "tok-b")
    with django_capture_on_commit_callbacks(execute=True):
        client_for(a).post("/api/v1/users/b/follow/")
    assert [m.body for _, m in outbox] == ["@a started following you"]


def test_community_push_carries_the_slug_to_open_it(make_user, client_for, outbox, django_capture_on_commit_callbacks):
    owner, fan = make_user("owner"), make_user("fan")
    register(client_for(owner), "tok-owner")
    community = {"slug": "night-owls", "name": "Night owls", "description": "", "rules": "", "visibility": "private"}
    assert client_for(owner).post("/api/v1/communities/", community, format="json").status_code == 201
    with django_capture_on_commit_callbacks(execute=True):
        client_for(fan).post("/api/v1/communities/night-owls/join/")
    ((_, message),) = outbox
    assert message.data["community_slug"] == "night-owls" and message.data["community"] == "Night owls"


def test_invalid_tokens_are_pruned(make_user, client_for, django_capture_on_commit_callbacks):
    a, b = make_user("a"), make_user("b")
    register(client_for(b), "bad-token")
    register(client_for(b), "tok-good")
    with django_capture_on_commit_callbacks(execute=True):
        client_for(a).post("/api/v1/users/b/follow/")
    assert list(Device.objects.values_list("token", flat=True)) == ["tok-good"]


def test_device_ownership_and_logout_all(make_user, client_for):
    a, b = make_user("a"), make_user("b")
    device = register(client_for(a), "shared-phone")
    assert "token" not in device
    assert client_for(b).delete(f"/api/v1/devices/{device['id']}/").status_code == 404
    # same physical phone, new account signs in -> token moves
    register(client_for(b), "shared-phone")
    assert Device.objects.get(token="shared-phone").user == b
    client_for(b).post("/api/v1/auth/logout-all/")
    assert not Device.objects.exists()


def test_provider_selection():
    with override_settings(PUSH_PROVIDER="disabled"):
        assert get_provider().send(["x"], PushMessage("t", "b")).sent == 0
    with override_settings(PUSH_PROVIDER="fake", ALLOW_FAKE_PROVIDERS=False), pytest.raises(ImproperlyConfigured):
        get_provider()
    with (
        override_settings(PUSH_PROVIDER="fcm", FCM_PROJECT_ID="", FCM_SERVICE_ACCOUNT_FILE=""),
        pytest.raises(ImproperlyConfigured),
    ):
        get_provider()


class _Creds:
    valid, token = True, "access-123"


def test_fcm_provider_payload_and_unregistered():
    seen = []

    def handler(request):
        body = json.loads(request.content)
        seen.append((request.headers["authorization"], request.url.path, body))
        if body["message"]["token"] == "gone":
            return httpx.Response(404, json={"error": {"details": [{"errorCode": "UNREGISTERED"}]}})
        if body["message"]["token"] == "flaky":
            return httpx.Response(503)
        return httpx.Response(200, json={"name": "projects/p/messages/1"})

    provider = FCMProvider("vyra-test", _Creds(), transport=httpx.MockTransport(handler))
    result = provider.send(
        ["ok", "gone", "flaky"], PushMessage("VYRA", "New message from @a", {"n": 1, "channel": "messages"}, "conv-1")
    )
    assert (result.sent, result.invalid_tokens, result.failed) == (1, ["gone"], 1)
    auth, path, body = seen[0]
    assert auth == "Bearer access-123" and path == "/v1/projects/vyra-test/messages:send"
    assert body["message"]["data"] == {"n": "1", "channel": "messages"}
    assert body["message"]["android"]["collapse_key"] == "conv-1"
    assert body["message"]["android"]["notification"]["channel_id"] == "messages"


FCM_ERROR = "type.googleapis.com/google.firebase.fcm.v1.FcmError"
BAD_REQUEST = "type.googleapis.com/google.rpc.BadRequest"


# Shapes returned by the real FCM API on 2026-12-07.
@pytest.mark.parametrize(
    "status,details,pruned",
    [
        (404, [{"@type": FCM_ERROR, "errorCode": "UNREGISTERED"}], True),
        (
            400,
            [
                {"@type": FCM_ERROR, "errorCode": "INVALID_ARGUMENT"},
                {"@type": BAD_REQUEST, "fieldViolations": [{"field": "message.token"}]},
            ],
            True,
        ),
        (
            400,
            [
                {"@type": BAD_REQUEST, "fieldViolations": [{"field": "message.data"}]},
                {"@type": FCM_ERROR, "errorCode": "INVALID_ARGUMENT"},
            ],
            False,
        ),
        (400, [{"@type": BAD_REQUEST}, {"@type": FCM_ERROR, "errorCode": "INVALID_ARGUMENT"}], False),  # too large
        (404, [], False),
        (403, [], False),  # wrong project
    ],
)
def test_fcm_only_drops_a_device_when_its_token_is_the_problem(status, details, pruned):
    transport = httpx.MockTransport(lambda r: httpx.Response(status, json={"error": {"details": details}}))
    result = FCMProvider("p", _Creds(), transport=transport).send(["tok"], PushMessage("VYRA", "hi"))
    assert (result.invalid_tokens, result.failed) == ((["tok"], 0) if pruned else ([], 1))


def test_android_gets_data_for_the_app_and_others_a_finished_notification(
    make_user, client_for, outbox, django_capture_on_commit_callbacks
):
    a, b = make_user("a"), make_user("b")
    register(client_for(b), "tok-phone")
    client_for(b).post("/api/v1/devices/", {"token": "tok-web", "platform": "web"})
    with django_capture_on_commit_callbacks(execute=True):
        client_for(a).post("/api/v1/users/b/follow/")
    assert {t: m.data_only for t, m in outbox} == {"tok-phone": True, "tok-web": False}
    assert all(m.data["type"] == "follow" and m.data["actor"] == "a" for _, m in outbox)


def test_fcm_payload_for_the_app_has_no_notification():
    seen = []

    def handler(request):
        seen.append(json.loads(request.content)["message"])
        return httpx.Response(200, json={})

    provider = FCMProvider("vyra-test", _Creds(), transport=httpx.MockTransport(handler))
    provider.send(["ok"], PushMessage("VYRA", "New message from @a", {"type": "message"}, "conv-1", data_only=True))
    assert seen == [
        {
            "token": "ok",
            "data": {"type": "message", "title": "VYRA", "body": "New message from @a", "tag": "conv-1"},
            "android": {"priority": "HIGH"},
        }
    ]


def test_fcm_payload_can_expire():
    seen = []

    def handler(request):
        seen.append(json.loads(request.content)["message"])
        return httpx.Response(200, json={})

    provider = FCMProvider("vyra-test", _Creds(), transport=httpx.MockTransport(handler))
    provider.send(["ok"], PushMessage("VYRA", "Incoming call", {"type": "call"}, data_only=True, ttl_seconds=45))
    provider.send(["ok"], PushMessage("VYRA", "Incoming call", {"type": "call"}, ttl_seconds=45))
    assert [m["android"]["ttl"] for m in seen] == ["45s", "45s"]
