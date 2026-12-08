import pytest
from channels.testing.websocket import WebsocketCommunicator

from apps.accounts.services import issue_tokens, revoke_all_sessions
from apps.realtime.events import send_to_users
from config.asgi import application

pytestmark = [pytest.mark.django_db(transaction=True), pytest.mark.asyncio]


async def connect(token=None):
    path = f"/ws/?token={token}" if token else "/ws/"
    comm = WebsocketCommunicator(application, path, headers=[(b"origin", b"http://localhost"), (b"host", b"localhost")])
    connected, code = await comm.connect()
    return comm, connected, code


async def test_rejects_missing_and_bad_tokens():
    _, connected, code = await connect()
    assert not connected and code == 4401
    _, connected, code = await connect("not-a-jwt")
    assert not connected and code == 4401


async def test_connect_ping_and_receive_events(make_user):
    from asgiref.sync import sync_to_async

    user = await sync_to_async(make_user)("ws_user")
    token = (await sync_to_async(issue_tokens)(user))["access"]
    comm, connected, _ = await connect(token)
    assert connected
    assert (await comm.receive_json_from())["type"] == "connected"

    await comm.send_json_to({"action": "ping"})
    assert (await comm.receive_json_from())["type"] == "pong"

    await comm.send_json_to({"action": "nope"})
    assert (await comm.receive_json_from())["data"]["code"] == "unknown_action"

    await sync_to_async(send_to_users)([user.pk], "test.event", {"hello": "world"})
    assert await comm.receive_json_from() == {"type": "test.event", "data": {"hello": "world"}}
    await comm.disconnect()


async def test_revoked_session_cannot_connect(make_user):
    from asgiref.sync import sync_to_async

    user = await sync_to_async(make_user)("revoked")
    token = (await sync_to_async(issue_tokens)(user))["access"]
    await sync_to_async(revoke_all_sessions)(user)
    _, connected, code = await connect(token)
    assert not connected and code == 4401


async def test_token_in_the_authorization_header(make_user):
    from asgiref.sync import sync_to_async

    user = await sync_to_async(make_user)("header_user")
    token = (await sync_to_async(issue_tokens)(user))["access"]

    async def connect_with(authorization):
        headers = [
            (b"origin", b"http://localhost"),
            (b"host", b"localhost"),
            (b"authorization", authorization.encode()),
        ]
        comm = WebsocketCommunicator(application, "/ws/", headers=headers)
        return comm, *(await comm.connect())

    comm, connected, _ = await connect_with(f"Bearer {token}")
    assert connected
    await comm.disconnect()
    for bad in (f"Basic {token}", "Bearer nope", "Bearer"):
        _, connected, code = await connect_with(bad)
        assert not connected and code == 4401


async def test_redis_outwaits_a_quiet_socket():
    """Otherwise every connection without events ends after a few seconds."""
    from channels_redis.core import RedisChannelLayer

    from config.settings import base

    layer = RedisChannelLayer(**base.CHANNEL_LAYERS["default"]["CONFIG"])
    pool = layer.create_pool(0)
    assert pool.connection_kwargs["socket_timeout"] > layer.brpop_timeout
