from datetime import timedelta

import pytest
from django.core.files.uploadedfile import SimpleUploadedFile
from django.utils import timezone

from apps.messaging.models import Attachment, Message

pytestmark = pytest.mark.django_db


def dm(client, username):
    res = client.post("/api/v1/conversations/direct/", {"username": username})
    assert res.status_code == 200, res.content
    return res.json()


def send(client, conversation_id, body="Hi", **extra):
    return client.post(f"/api/v1/conversations/{conversation_id}/messages/", {"body": body, **extra})


def inbox(client, box="inbox"):
    return client.get("/api/v1/conversations/", {"box": box}).json()["results"]


def test_direct_chat_between_followers_is_active(make_user, client_for):
    diana, kevin = make_user("diana"), make_user("kevin")
    client_for(kevin).post("/api/v1/users/diana/follow/")  # kevin follows diana
    conv = dm(client_for(diana), "kevin")
    assert send(client_for(diana), conv["id"], "See you soon! 😊").status_code == 201
    k_inbox = inbox(client_for(kevin))
    assert [c["id"] for c in k_inbox] == [conv["id"]]
    assert k_inbox[0]["unread_count"] == 1
    assert k_inbox[0]["last_message"]["body"] == "See you soon! 😊"
    # same pair -> same conversation
    assert dm(client_for(kevin), "diana")["id"] == conv["id"]


def test_message_request_flow(make_user, client_for):
    stranger, me = make_user("stranger"), make_user("me")
    conv = dm(client_for(stranger), "me")
    for i in range(3):
        assert send(client_for(stranger), conv["id"], f"hello {i}").status_code == 201
    assert send(client_for(stranger), conv["id"], "hello??").status_code == 403  # request limit
    assert inbox(client_for(me)) == []
    assert [c["id"] for c in inbox(client_for(me), "requests")] == [conv["id"]]
    # can read but not reply before accepting
    assert len(client_for(me).get(f"/api/v1/conversations/{conv['id']}/messages/").json()["results"]) == 3
    assert send(client_for(me), conv["id"], "hey").status_code == 403
    assert client_for(me).post(f"/api/v1/conversations/{conv['id']}/accept/").status_code == 204
    assert send(client_for(me), conv["id"], "hey").status_code == 201
    assert send(client_for(stranger), conv["id"], "thanks").status_code == 201
    assert [c["id"] for c in inbox(client_for(me))] == [conv["id"]]


def test_declined_request_is_silent_and_hides_history(make_user, client_for):
    stranger, me = make_user("stranger"), make_user("me")
    conv = dm(client_for(stranger), "me")
    send(client_for(stranger), conv["id"], "spam")
    assert client_for(me).post(f"/api/v1/conversations/{conv['id']}/decline/").status_code == 204
    assert inbox(client_for(me), "requests") == []
    assert client_for(me).get(f"/api/v1/conversations/{conv['id']}/").status_code == 404
    # a new message re-opens it as a request, without the old history
    assert send(client_for(stranger), conv["id"], "please").status_code == 201
    msgs = client_for(me).get(f"/api/v1/conversations/{conv['id']}/messages/").json()["results"]
    assert [m["body"] for m in msgs] == ["please"]


def test_requests_can_be_turned_off(make_user, client_for):
    stranger, me = make_user("stranger"), make_user("me")
    client_for(me).patch("/api/v1/me/settings/", {"allow_message_requests": False}, format="json")
    assert client_for(stranger).post("/api/v1/conversations/direct/", {"username": "me"}).status_code == 403


def test_blocked_users_cannot_message(make_user, client_for):
    a, b = make_user("a"), make_user("b")
    client_for(b).post("/api/v1/users/a/follow/")
    conv = dm(client_for(a), "b")
    send(client_for(a), conv["id"])
    client_for(b).post("/api/v1/users/a/block/")
    assert send(client_for(a), conv["id"]).status_code == 403
    assert client_for(a).post("/api/v1/conversations/direct/", {"username": "b"}).status_code == 404


def test_non_members_cannot_see_conversation(make_user, client_for):
    a, _b, snoop = make_user("a"), make_user("b"), make_user("snoop")
    conv = dm(client_for(a), "b")
    send(client_for(a), conv["id"], "private")
    for url in (f"/api/v1/conversations/{conv['id']}/", f"/api/v1/conversations/{conv['id']}/messages/"):
        assert client_for(snoop).get(url).status_code == 404
    assert send(client_for(snoop), conv["id"]).status_code == 404


def test_client_id_makes_sends_idempotent(make_user, client_for):
    a, _b = make_user("a"), make_user("b")
    conv = dm(client_for(a), "b")
    first = send(client_for(a), conv["id"], "once", client_id="abc-123")
    retry = send(client_for(a), conv["id"], "once", client_id="abc-123")
    assert first.status_code == 201 and retry.status_code == 200
    assert first.json()["id"] == retry.json()["id"]
    assert Message.objects.filter(client_id="abc-123").count() == 1


def test_reply_reactions_unsend_and_hide(make_user, client_for):
    a, b = make_user("a"), make_user("b")
    client_for(b).post("/api/v1/users/a/follow/")
    conv = dm(client_for(a), "b")
    first = send(client_for(a), conv["id"], "Dream bigger!").json()
    reply = send(client_for(b), conv["id"], "Yes!", reply_to_id=first["id"]).json()
    assert reply["reply_to"]["body"] == "Dream bigger!"

    assert client_for(b).post(f"/api/v1/messages/{first['id']}/react/", {"emoji": "🔥"}).status_code == 204
    assert client_for(b).post(f"/api/v1/messages/{first['id']}/react/", {"emoji": "🦄"}).status_code == 400
    msgs = {m["id"]: m for m in client_for(a).get(f"/api/v1/conversations/{conv['id']}/messages/").json()["results"]}
    assert msgs[first["id"]]["reactions"] == [{"user_id": str(b.pk), "emoji": "🔥"}]

    assert client_for(b).post(f"/api/v1/messages/{first['id']}/unsend/").status_code == 403  # not the sender
    assert client_for(a).post(f"/api/v1/messages/{first['id']}/unsend/").status_code == 204
    msgs = {m["id"]: m for m in client_for(b).get(f"/api/v1/conversations/{conv['id']}/messages/").json()["results"]}
    assert msgs[first["id"]]["is_unsent"] is True and msgs[first["id"]]["body"] == ""
    assert msgs[first["id"]]["reactions"] == []

    client_for(b).post(f"/api/v1/messages/{reply['id']}/hide/")
    b_ids = [m["id"] for m in client_for(b).get(f"/api/v1/conversations/{conv['id']}/messages/").json()["results"]]
    a_ids = [m["id"] for m in client_for(a).get(f"/api/v1/conversations/{conv['id']}/messages/").json()["results"]]
    assert reply["id"] not in b_ids and reply["id"] in a_ids


def test_unsend_window(make_user, client_for):
    a, _b = make_user("a"), make_user("b")
    conv = dm(client_for(a), "b")
    msg = send(client_for(a), conv["id"]).json()
    Message.objects.filter(pk=msg["id"]).update(created_at=timezone.now() - timedelta(minutes=16))
    assert client_for(a).post(f"/api/v1/messages/{msg['id']}/unsend/").status_code == 403


def test_read_state_and_receipts(make_user, client_for):
    a, b = make_user("a"), make_user("b")
    client_for(b).post("/api/v1/users/a/follow/")
    conv = dm(client_for(a), "b")
    send(client_for(a), conv["id"], "1")
    send(client_for(a), conv["id"], "2")
    assert inbox(client_for(b))[0]["unread_count"] == 2
    assert client_for(b).post(f"/api/v1/conversations/{conv['id']}/read/").status_code == 204
    assert inbox(client_for(b))[0]["unread_count"] == 0
    members = {
        m["user"]["username"]: m for m in client_for(a).get(f"/api/v1/conversations/{conv['id']}/").json()["members"]
    }
    assert members["b"]["last_read_at"] is not None
    client_for(b).patch("/api/v1/me/settings/", {"read_receipts_enabled": False}, format="json")
    members = {
        m["user"]["username"]: m for m in client_for(a).get(f"/api/v1/conversations/{conv['id']}/").json()["members"]
    }
    assert members["b"]["last_read_at"] is None


def test_mute_and_clear(make_user, client_for):
    a, b = make_user("a"), make_user("b")
    client_for(b).post("/api/v1/users/a/follow/")
    conv = dm(client_for(a), "b")
    send(client_for(a), conv["id"], "old")
    client_for(b).post(f"/api/v1/conversations/{conv['id']}/mute/")
    assert inbox(client_for(b))[0]["is_muted"] is True
    client_for(b).post(f"/api/v1/conversations/{conv['id']}/clear/")
    assert client_for(b).get(f"/api/v1/conversations/{conv['id']}/messages/").json()["results"] == []
    assert len(client_for(a).get(f"/api/v1/conversations/{conv['id']}/messages/").json()["results"]) == 1


def test_group_lifecycle(make_user, client_for):
    admin, b, c, d = make_user("admin"), make_user("b"), make_user("c"), make_user("d")
    for u in (b, c, d):
        client_for(u).post("/api/v1/users/admin/follow/")
    res = client_for(admin).post("/api/v1/conversations/group/", {"title": "Tech Community", "usernames": ["b", "c"]})
    assert res.status_code == 201, res.content
    group = res.json()
    assert group["my_role"] == "admin" and len(group["members"]) == 3
    assert inbox(client_for(b))[0]["title"] == "Tech Community"

    assert client_for(b).post(f"/api/v1/conversations/{group['id']}/members/", {"usernames": ["d"]}).status_code == 403
    assert (
        client_for(admin).post(f"/api/v1/conversations/{group['id']}/members/", {"usernames": ["d"]}).status_code == 200
    )
    assert client_for(admin).patch(f"/api/v1/conversations/{group['id']}/", {"title": "Devs"}).status_code == 200
    assert client_for(admin).delete(f"/api/v1/conversations/{group['id']}/members/c/").status_code == 204
    assert client_for(c).get(f"/api/v1/conversations/{group['id']}/messages/").status_code == 404

    # admin leaves -> the oldest remaining member becomes admin
    client_for(admin).post(f"/api/v1/conversations/{group['id']}/leave/")
    detail = client_for(b).get(f"/api/v1/conversations/{group['id']}/").json()
    assert {m["user"]["username"]: m["role"] for m in detail["members"]}["b"] == "admin"
    bodies = [m["body"] for m in client_for(b).get(f"/api/v1/conversations/{group['id']}/messages/").json()["results"]]
    assert "@admin left" in bodies and "@admin created the group" in bodies


def test_group_needs_two_others_and_no_blocked(make_user, client_for):
    admin = make_user("admin")
    make_user("b")
    make_user("c")
    client = client_for(admin)
    assert client.post("/api/v1/conversations/group/", {"title": "x", "usernames": ["b"]}).status_code == 400
    client.post("/api/v1/users/c/block/")
    assert client.post("/api/v1/conversations/group/", {"title": "x", "usernames": ["b", "c"]}).status_code == 400


def test_attachments_are_member_only(make_user, client_for, image_file):
    a, b, snoop = make_user("a"), make_user("b"), make_user("snoop")
    conv = dm(client_for(a), "b")
    att = (
        client_for(a)
        .post("/api/v1/messages/attachments/", {"file": image_file(exif_gps=True)}, format="multipart")
        .json()
    )
    assert att["kind"] == "image"
    msg = send(client_for(a), conv["id"], "", attachment_id=att["id"]).json()
    assert msg["kind"] == "attachment"
    url = f"/api/v1/messages/attachments/{att['id']}/"
    assert client_for(b).get(url).status_code == 200
    assert client_for(snoop).get(url).status_code == 404
    # can't reuse an attachment
    assert send(client_for(a), conv["id"], "", attachment_id=att["id"]).status_code == 400


def test_voice_note_and_file_rules(make_user, client_for):
    user = make_user()
    client = client_for(user)
    voice = SimpleUploadedFile("note.m4a", b"\x00" * 100, content_type="audio/mp4")
    res = client.post(
        "/api/v1/messages/attachments/", {"file": voice, "kind": "voice", "duration_seconds": 12.5}, format="multipart"
    )
    assert res.status_code == 201 and res.json()["kind"] == "voice" and res.json()["duration_seconds"] == 12.5
    too_long = SimpleUploadedFile("note.m4a", b"\x00", content_type="audio/mp4")
    res = client.post(
        "/api/v1/messages/attachments/",
        {"file": too_long, "kind": "voice", "duration_seconds": 999},
        format="multipart",
    )
    assert res.status_code == 400
    pdf = SimpleUploadedFile("cv.pdf", b"%PDF-1.4", content_type="application/pdf")
    assert client.post("/api/v1/messages/attachments/", {"file": pdf}, format="multipart").json()["kind"] == "file"
    exe = SimpleUploadedFile("x.exe", b"MZ", content_type="application/x-msdownload")
    assert client.post("/api/v1/messages/attachments/", {"file": exe}, format="multipart").status_code == 400
    assert Attachment.objects.count() == 2


def test_shared_post_preview_respects_viewer_permissions(make_user, client_for, create_post):
    author, a, b = make_user("author"), make_user("a"), make_user("b")
    client_for(a).post("/api/v1/users/author/follow/")
    post = create_post(author, "followers only", visibility="followers")
    conv = dm(client_for(a), "b")
    msg = send(client_for(a), conv["id"], "look", shared_post_id=post["id"]).json()
    assert msg["shared_post"]["id"] == post["id"]  # sender can see it
    b_msgs = client_for(b).get(f"/api/v1/conversations/{conv['id']}/messages/").json()["results"]
    assert b_msgs[0]["shared_post"] is None  # recipient can't: shown as unavailable


def test_inbox_preview_respects_hidden_and_cleared_messages(make_user, client_for):
    diana, kevin = make_user("diana"), make_user("kevin")
    d, k = client_for(diana), client_for(kevin)
    k.post("/api/v1/users/diana/follow/")
    conv = dm(d, "kevin")
    send(d, conv["id"], "first")
    second = send(d, conv["id"], "second").json()
    assert k.post(f"/api/v1/messages/{second['id']}/hide/").status_code in (200, 204)
    assert inbox(k)[0]["last_message"]["body"] == "first"  # hidden for kevin only
    assert inbox(d)[0]["last_message"]["body"] == "second"
    assert k.post(f"/api/v1/conversations/{conv['id']}/clear/").status_code in (200, 204)
    assert inbox(k)[0]["last_message"] is None  # cleared chat: no preview
    send(d, conv["id"], "third")
    assert inbox(k)[0]["last_message"]["body"] == "third"


def test_messages_from_a_deleted_account_keep_their_text_without_attachments(make_user, client_for, image_file):
    """Product decision (ADR-046): recipients keep the text; the sender is null, attachments go."""
    from apps.accounts.services import delete_account

    leaver, friend = make_user("leaver"), make_user("friend")
    client_for(friend).post("/api/v1/users/leaver/follow/")
    conv = dm(client_for(leaver), "friend")
    assert send(client_for(leaver), conv["id"], "Meet at 6?").status_code == 201
    att = client_for(leaver).post("/api/v1/messages/attachments/", {"file": image_file()}, format="multipart").json()
    assert send(client_for(leaver), conv["id"], "", attachment_id=att["id"]).status_code == 201

    delete_account(leaver)

    msgs = client_for(friend).get(f"/api/v1/conversations/{conv['id']}/messages/").json()["results"]
    by_body = {m["body"]: m for m in msgs}
    assert by_body["Meet at 6?"]["sender"] is None
    assert not Attachment.objects.filter(pk=att["id"]).exists()
    assert all(m["sender"] is None for m in msgs)
