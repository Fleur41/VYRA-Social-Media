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
    assert (await comm.connect())[0]
    assert (await comm.receive_json_from())["type"] == "connected"
    return comm


@pytest.fixture
def setup_call(make_user, client_for):
    def _setup():
        a, b, outsider = make_user("a"), make_user("b"), make_user("outsider")
        client_for(b).post("/api/v1/users/a/follow/")
        conv = client_for(a).post("/api/v1/conversations/direct/", {"username": "b"}).json()
        client_for(a).post(f"/api/v1/conversations/{conv['id']}/messages/", {"body": "hi"})
        return a, b, outsider, conv

    return _setup


async def test_ring_signal_and_hangup(setup_call, client_for):
    a, b, outsider, conv = await sync_to_async(setup_call)()
    a_sock, b_sock, o_sock = await socket_for(a), await socket_for(b), await socket_for(outsider)

    call = (
        await sync_to_async(
            lambda: client_for(a).post(f"/api/v1/conversations/{conv['id']}/calls/", {"kind": "video"})
        )()
    ).json()
    ring = await b_sock.receive_json_from()
    assert ring["type"] == "call.incoming" and ring["data"]["id"] == call["id"]
    # b skips the new-message noise from setup; a gets nothing yet
    offer = {"sdp": "v=0...", "type": "offer"}
    await a_sock.send_json_to(
        {"action": "call.signal", "call_id": call["id"], "to": str(b.pk), "signal": "offer", "payload": offer}
    )
    event = await b_sock.receive_json_from()
    assert event == {
        "type": "call.signal",
        "data": {"call_id": call["id"], "from": str(a.pk), "signal": "offer", "payload": offer},
    }

    # outsiders can't inject signals, and invited-but-not-joined users can't send yet
    await o_sock.send_json_to(
        {"action": "call.signal", "call_id": call["id"], "to": str(b.pk), "signal": "offer", "payload": {}}
    )
    assert (await o_sock.receive_json_from())["data"]["code"] == "not_in_call"
    await b_sock.send_json_to(
        {"action": "call.signal", "call_id": call["id"], "to": str(a.pk), "signal": "answer", "payload": {}}
    )
    assert (await b_sock.receive_json_from())["data"]["code"] == "not_in_call"
    await a_sock.send_json_to(
        {"action": "call.signal", "call_id": call["id"], "to": str(b.pk), "signal": "bogus", "payload": {}}
    )
    assert (await a_sock.receive_json_from())["data"]["code"] == "invalid_signal"

    await sync_to_async(lambda: client_for(b).post(f"/api/v1/calls/{call['id']}/accept/"))()
    assert (await a_sock.receive_json_from())["data"]["status"] == "active"
    assert (await b_sock.receive_json_from())["data"]["status"] == "active"
    await b_sock.send_json_to(
        {"action": "call.signal", "call_id": call["id"], "to": str(a.pk), "signal": "answer", "payload": {"sdp": "x"}}
    )
    assert (await a_sock.receive_json_from())["data"]["signal"] == "answer"

    await sync_to_async(lambda: client_for(a).post(f"/api/v1/calls/{call['id']}/leave/"))()
    assert (await b_sock.receive_json_from())["data"]["status"] == "ended"
    await b_sock.send_json_to(
        {"action": "call.signal", "call_id": call["id"], "to": str(a.pk), "signal": "ice_candidate", "payload": {}}
    )
    assert (await b_sock.receive_json_from())["data"]["code"] == "not_in_call"
    assert await o_sock.receive_nothing()
    for s in (a_sock, b_sock, o_sock):
        await s.disconnect()
