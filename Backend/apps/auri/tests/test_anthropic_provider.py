"""The real adapter, against a stand-in for the SDK client (no network, no key)."""

from types import SimpleNamespace

import anthropic
import httpx2
import pytest
from django.test import override_settings

from apps.auri.providers.anthropic_provider import FALLBACK_BETA, AnthropicProvider
from apps.auri.providers.base import AIFailed, AIUnavailable
from apps.auri.tools import tool_definitions


class Block(SimpleNamespace):
    def to_dict(self):
        return dict(self.__dict__)


def message(content, stop_reason="end_turn", stop_details=None):
    return SimpleNamespace(
        content=content,
        stop_reason=stop_reason,
        stop_details=stop_details,
        model="claude-opus-5-5",
        _request_id="req_123",
        usage=SimpleNamespace(
            input_tokens=100, output_tokens=40, cache_read_input_tokens=900, cache_creation_input_tokens=0
        ),
    )


class FakeStream:
    def __init__(self, msg, chunks, error=None):
        self.msg, self.chunks, self.error = msg, chunks, error

    async def __aenter__(self):
        if self.error:
            raise self.error
        return self

    async def __aexit__(self, *exc):
        return False

    @property
    def text_stream(self):
        async def gen():
            for c in self.chunks:
                yield c

        return gen()

    async def get_final_message(self):
        return self.msg


class FakeClient:
    def __init__(self, msg=None, chunks=(), error=None):
        self.calls = []
        outer = self

        class Messages:
            def stream(self, **kwargs):
                outer.calls.append(kwargs)
                return FakeStream(msg, chunks, error)

            async def create(self, **kwargs):
                outer.calls.append(kwargs)
                if error:
                    raise error
                return msg

        self.beta = SimpleNamespace(messages=Messages())


def _status_error(cls, code):
    request = httpx2.Request("POST", "https://api.anthropic.com/v1/messages")
    return cls("err", response=httpx2.Response(code, request=request), body=None)


@pytest.mark.asyncio
async def test_request_shape_streaming_and_usage():
    msg = message(
        [Block(type="text", text="Hi!"), Block(type="tool_use", id="tu_1", name="list_missions", input={})], "tool_use"
    )
    client = FakeClient(msg, chunks=["Hi", "!"])
    provider = AnthropicProvider(client=client)
    seen = []

    async def on_text(t):
        seen.append(t)

    turn = await provider.converse(
        system=[{"type": "text", "text": "sys"}], messages=[], tools=tool_definitions(), on_text=on_text
    )
    kwargs = client.calls[0]
    assert kwargs["model"] == "claude-opus-5-5"
    assert kwargs["output_config"] == {"effort": "medium"}
    assert kwargs["betas"] == [FALLBACK_BETA] and kwargs["fallbacks"] == "default"
    assert kwargs["cache_control"] == {"type": "ephemeral"}
    assert "thinking" not in kwargs and "temperature" not in kwargs
    assert all(t["strict"] and t["eager_input_streaming"] for t in kwargs["tools"])
    assert seen == ["Hi", "!"]
    assert turn.text == "Hi!" and turn.stop_reason == "tool_use"
    assert turn.tool_calls[0].name == "list_missions" and turn.tool_calls[0].input == {}
    assert turn.usage.cache_read_tokens == 900 and turn.request_id == "req_123"
    assert turn.assistant_content[1]["type"] == "tool_use"  # replayed unchanged within the turn


@pytest.mark.asyncio
async def test_refusal_category_is_surfaced():
    msg = message([], "refusal", SimpleNamespace(category="cyber", explanation="..."))
    turn = await AnthropicProvider(client=FakeClient(msg)).converse(system=[], messages=[], tools=[])
    assert turn.stop_reason == "refusal" and turn.refusal_category == "cyber"


@pytest.mark.asyncio
@override_settings(AURI_REFUSAL_FALLBACK=False)
async def test_fallback_can_be_disabled():
    client = FakeClient(message([Block(type="text", text="ok")]))
    await AnthropicProvider(client=client).converse(system=[], messages=[], tools=[])
    assert "fallbacks" not in client.calls[0] and "betas" not in client.calls[0]


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "error,expected",
    [
        (_status_error(anthropic.AuthenticationError, 401), AIUnavailable),
        (_status_error(anthropic.RateLimitError, 429), AIFailed),
        (_status_error(anthropic.InternalServerError, 500), AIFailed),
        (anthropic.APITimeoutError(request=httpx2.Request("POST", "https://api.anthropic.com")), AIFailed),
    ],
)
async def test_errors_map_to_honest_failures(error, expected):
    with pytest.raises(expected):
        await AnthropicProvider(client=FakeClient(error=error)).converse(system=[], messages=[], tools=[])


@pytest.mark.asyncio
async def test_structured_output_uses_json_schema():
    schema = {
        "type": "object",
        "properties": {"captions": {"type": "array", "items": {"type": "string"}}},
        "required": ["captions"],
        "additionalProperties": False,
    }
    client = FakeClient(message([Block(type="text", text='{"captions": ["a", "b"]}')]))
    data, usage = await AnthropicProvider(client=client).structured(system="s", prompt="p", schema=schema)
    assert data == {"captions": ["a", "b"]} and usage.output_tokens == 40
    assert client.calls[0]["output_config"]["format"] == {"type": "json_schema", "schema": schema}


@override_settings(ANTHROPIC_API_KEY="")
def test_missing_key_is_unavailable():
    with pytest.raises(AIUnavailable):
        AnthropicProvider()
