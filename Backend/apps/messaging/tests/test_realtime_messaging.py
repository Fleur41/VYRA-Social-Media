import pytest
from asgiref.sync import sync_to_async
from channels.testing.websocket import WebsocketCommunicator

from apps.accounts.services import issue_tokens
from config.asgi import application

pytestmark = [pytest.mark.django_db(transaction=True), pytest.mark.asyncio]


async def socket_for(user):
    token = (await sync_to_async(issue_tokens)(user))["access"]
    comm = WebsocketCommunicator(
        application, f"/ws/?token={token}", headers=[(b"origin", b"http://localhost"), (b"host", b"localhost")]
    )
    connected, _ = await comm.connect()
    assert connected
    assert (await comm.receive_json_from())["type"] == "connected"
    return comm


@pytest.fixture
def chat(make_user, client_for):
    def _chat():
        a, b = make_user("a"), make_user("b")
        client_for(b).post("/api/v1/users/a/follow/")
        conv = client_for(a).post("/api/v1/conversations/direct/", {"username": "b"}).json()
        return a, b, conv

    return _chat


async def test_message_events_are_pushed(chat, client_for):
    a, b, conv = await sync_to_async(chat)()
    b_sock = await socket_for(b)

    res = await sync_to_async(lambda *args, **kw: client_for(a).post(*args, **kw))(
        f"/api/v1/conversations/{conv['id']}/messages/", {"body": "Hello!"}
    )
    event = await b_sock.receive_json_from()
    assert event["type"] == "message.new"
    assert event["data"]["body"] == "Hello!"
    assert event["data"]["conversation_id"] == conv["id"]

    msg_id = res.json()["id"]
    await sync_to_async(lambda *args, **kw: client_for(b).post(*args, **kw))(
        f"/api/v1/messages/{msg_id}/react/", {"emoji": "🔥"}
    )
    event = await b_sock.receive_json_from()
    assert event["type"] == "message.reactions" and event["data"]["reactions"][0]["emoji"] == "🔥"

    a_sock = await socket_for(a)
    await sync_to_async(lambda *args, **kw: client_for(b).post(*args, **kw))(
        f"/api/v1/conversations/{conv['id']}/read/"
    )
    event = await a_sock.receive_json_from()
    assert event["type"] == "conversation.read" and event["data"]["user_id"] == str(b.pk)
    await a_sock.disconnect()
    await b_sock.disconnect()


async def test_typing_indicator_only_reaches_members(chat, make_user):
    a, b, conv = await sync_to_async(chat)()
    outsider = await sync_to_async(make_user)("outsider")
    a_sock, b_sock, o_sock = await socket_for(a), await socket_for(b), await socket_for(outsider)

    await a_sock.send_json_to({"action": "typing", "conversation_id": conv["id"], "is_typing": True})
    event = await b_sock.receive_json_from()
    assert event == {"type": "typing", "data": {"conversation_id": conv["id"], "user_id": str(a.pk), "is_typing": True}}
    assert await o_sock.receive_nothing()

    await o_sock.send_json_to({"action": "typing", "conversation_id": conv["id"]})
    assert (await o_sock.receive_json_from())["data"]["code"] == "not_a_member"
    assert await b_sock.receive_nothing()
    for s in (a_sock, b_sock, o_sock):
        await s.disconnect()


async def test_group_changes_are_pushed_to_members_only(make_user, client_for):
    def _people():
        a, b, c = make_user("a"), make_user("b"), make_user("c")
        for user in (b, c):
            client_for(user).post("/api/v1/users/a/follow/")
        return a, b, c

    a, b, c = await sync_to_async(_people)()
    b_sock, c_sock = await socket_for(b), await socket_for(c)
    post = sync_to_async(lambda user, *args: client_for(user).post(*args, format="json"))
    group = (await post(a, "/api/v1/conversations/group/", {"title": "Trip", "usernames": ["b", "c"]})).json()
    for sock in (b_sock, c_sock):
        event = await sock.receive_json_from()
        assert event["type"] == "message.new"
        assert event["data"]["kind"] == "system" and event["data"]["conversation_id"] == group["id"]

    await post(b, f"/api/v1/conversations/{group['id']}/leave/")
    assert (await c_sock.receive_json_from())["data"]["body"] == "@b left"
    assert await b_sock.receive_nothing()
    await b_sock.disconnect()
    await c_sock.disconnect()


async def test_shared_post_is_pushed(chat, client_for, create_post):
    a, b, conv = await sync_to_async(chat)()
    post = await sync_to_async(create_post)(a, "look at this")
    b_sock = await socket_for(b)
    res = await sync_to_async(
        lambda: client_for(a).post(
            f"/api/v1/conversations/{conv['id']}/messages/", {"body": "", "shared_post_id": post["id"]}
        )
    )()
    assert res.status_code == 201
    event = await b_sock.receive_json_from()
    assert event["type"] == "message.new" and event["data"]["shared_post"]["id"] == post["id"]
    await b_sock.disconnect()
