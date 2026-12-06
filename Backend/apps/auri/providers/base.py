"""
Provider-neutral shapes for AURI. Orchestration code only sees these, so the
model vendor can change without touching sessions, tools or quotas.
"""

from collections.abc import Awaitable, Callable
from dataclasses import dataclass, field


class AIUnavailable(Exception):
    """AI is switched off or not configured. Shown to users as an honest 503."""


class AIFailed(Exception):
    """The provider errored or timed out after retries."""


@dataclass
class Usage:
    input_tokens: int = 0
    output_tokens: int = 0
    cache_read_tokens: int = 0
    cache_write_tokens: int = 0

    @property
    def total(self):
        return self.input_tokens + self.output_tokens + self.cache_read_tokens + self.cache_write_tokens


@dataclass
class ToolCall:
    id: str
    name: str
    input: dict | None  # None = the model produced unparseable/invalid input
    raw_input: str = ""


@dataclass
class ProviderTurn:
    text: str
    tool_calls: list[ToolCall]
    stop_reason: str  # end_turn | tool_use | max_tokens | refusal | ...
    usage: Usage = field(default_factory=Usage)
    model: str = ""
    request_id: str = ""
    # Opaque assistant content to send back unchanged in the next request of the same turn
    # (keeps thinking/tool_use blocks intact for the tool loop).
    assistant_content: list = field(default_factory=list)
    refusal_category: str | None = None


OnText = Callable[[str], Awaitable[None]]


class AIProvider:
    name = "base"
    model = ""

    async def converse(
        self, *, system: list, messages: list, tools: list, on_text: OnText | None = None
    ) -> ProviderTurn:
        raise NotImplementedError

    async def structured(
        self, *, system: str, prompt: str, schema: dict, images: list[tuple[str, bytes]] | None = None
    ) -> tuple[dict, Usage]:
        """
        One-shot JSON output that matches `schema` (captions, ideas, alt text...). `images` are
        (media type, bytes) pairs sent with the prompt, only for features the user asked for.
        """
        raise NotImplementedError

    def tool_result_message(self, results: list[tuple[str, str, bool]]) -> dict:
        """[(tool_call_id, content, is_error)] -> a user message carrying the results."""
        return {
            "role": "user",
            "content": [
                {"type": "tool_result", "tool_use_id": tid, "content": content, "is_error": is_error}
                for tid, content, is_error in results
            ],
        }
