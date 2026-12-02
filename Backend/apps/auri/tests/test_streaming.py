import asyncio
import json

import pytest
from asgiref.sync import sync_to_async

from apps.auri import orchestrator
from apps.auri.models import AuriMessage, AuriSession
from apps.auri.providers.base import AIProvider, ProviderTurn, Usage

pytestmark = pytest.mark.django_db(transaction=True)


def parse_sse(raw):
    events = []
    for chunk in raw.decode().strip().split("\n\n"):
        lines = dict(line.split(": ", 1) for line in chunk.split("\n"))
        events.append((lines["event"], json.loads(lines["data"])))
    return events


def test_sse_stream_delivers_deltas_actions_and_done(make_user, client_for):
    client = client_for(make_user())
    sid = client.post("/api/v1/auri/sessions/", {}).json()["id"]
    res = client.post(f"/api/v1/auri/sessions/{sid}/messages/stream/", {"content": "hello there"})
    assert res.status_code == 200 and res["Content-Type"] == "text/event-stream"
    events = parse_sse(b"".join(res))
    kinds = [k for k, _ in events]
    assert kinds[0] == "delta" and kinds[-1] == "done"
    text = "".join(d["text"] for k, d in events if k == "delta")
    assert "You said: hello there" in text
    assert events[-1][1]["assistant_message"]["status"] == "complete"

    res = client.post(f"/api/v1/auri/sessions/{sid}/messages/stream/", {"content": "draft a post: hi all"})
    events = parse_sse(b"".join(res))
    assert [d["kind"] for k, d in events if k == "action"] == ["create_post"]


def test_stream_preflight_errors_are_plain_http(make_user, client_for, settings):
    settings.AURI_PROVIDER = "disabled"
    client = client_for(make_user())
    sid = client.post("/api/v1/auri/sessions/", {}).json()["id"]
    assert client.post(f"/api/v1/auri/sessions/{sid}/messages/stream/", {"content": "x"}).status_code == 503


class SlowProvider(AIProvider):
    """Writes a little, then hangs until cancelled (the user pressed Stop)."""

    name, model = "slow", "slow-1"

    async def converse(self, *, system, messages, tools, on_text=None):
        await on_text("Here is the start")
        await asyncio.sleep(3600)
        return ProviderTurn(text="", tool_calls=[], stop_reason="end_turn", usage=Usage())


@pytest.mark.django_db(transaction=True)
@pytest.mark.asyncio
async def test_stop_keeps_partial_reply(make_user, monkeypatch):
    user = await sync_to_async(make_user)()
    session = await AuriSession.objects.acreate(user=user)
    monkeypatch.setattr(orchestrator, "get_provider", lambda: SlowProvider())
    started = asyncio.Event()

    async def on_event(kind, data):
        started.set()

    task = asyncio.create_task(orchestrator.run_turn(user, session, "write me an essay", on_event=on_event))
    await asyncio.wait_for(started.wait(), 5)
    task.cancel()
    with pytest.raises(asyncio.CancelledError):
        await task
    reply = await AuriMessage.objects.aget(session=session, role="assistant")
    assert reply.status == "stopped" and reply.content == "Here is the start"
