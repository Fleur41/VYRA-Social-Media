"""
Deterministic provider for tests and local demos (requires ALLOW_FAKE_PROVIDERS).
Replies are clearly labelled, so nobody mistakes them for real AI output.

Scripted behaviour, keyed on the latest user text:
  "draft a post: <caption>"   -> calls propose_post
  "follow @<username>"        -> calls propose_follow
  "message @<user>: <text>"   -> calls propose_message
  "missions"                  -> calls list_missions
  "refuse"                    -> refusal
  "fail"                      -> provider error
  anything else               -> echo
"""

import re

from .base import AIFailed, AIProvider, ProviderTurn, ToolCall, Usage

PREFIX = "[demo AURI] "


class FakeAIProvider(AIProvider):
    name = "fake"
    model = "fake-auri-1"

    def _last_user_text(self, messages):
        for msg in reversed(messages):
            if msg["role"] != "user":
                continue
            content = msg["content"]
            if isinstance(content, str):
                return content, False
            if any(b.get("type") == "tool_result" for b in content):
                return "", True  # tool results came back: wrap up
            return " ".join(b.get("text", "") for b in content if b.get("type") == "text"), False
        return "", False

    def _call(self, name, data):
        return ToolCall(id=f"call_{name}", name=name, input=data, raw_input=str(data))

    async def converse(self, *, system, messages, tools, on_text=None):
        text, after_tools = self._last_user_text(messages)
        usage = Usage(input_tokens=50, output_tokens=20)
        if after_tools:
            reply, calls, stop = (
                PREFIX + "I've prepared that for you. Please review and confirm it in the app.",
                [],
                "end_turn",
            )
        elif text.strip().lower() == "fail":
            raise AIFailed("Demo provider failure.")
        elif text.strip().lower() == "refuse":
            return ProviderTurn(
                text="",
                tool_calls=[],
                stop_reason="refusal",
                usage=usage,
                model=self.model,
                refusal_category="general_harms",
            )
        elif m := re.match(r"(?i)draft a post:\s*(.+)", text.strip()):
            reply, calls, stop = (
                "",
                [self._call("propose_post", {"caption": m.group(1), "visibility": "public"})],
                "tool_use",
            )
        elif m := re.match(r"(?i)follow @([\w.]+)", text.strip()):
            reply, calls, stop = "", [self._call("propose_follow", {"username": m.group(1)})], "tool_use"
        elif m := re.match(r"(?i)message @([\w.]+):\s*(.+)", text.strip()):
            reply, calls, stop = (
                "",
                [self._call("propose_message", {"username": m.group(1), "body": m.group(2)})],
                "tool_use",
            )
        elif text.strip().lower() == "missions":
            reply, calls, stop = "", [self._call("list_missions", {})], "tool_use"
        else:
            reply, calls, stop = PREFIX + f"You said: {text.strip()}", [], "end_turn"
        if reply and on_text is not None:
            for word in reply.split(" "):
                await on_text(word + " ")
        content = ([{"type": "text", "text": reply}] if reply else []) + [
            {"type": "tool_use", "id": c.id, "name": c.name, "input": c.input} for c in calls
        ]
        return ProviderTurn(
            text=reply, tool_calls=calls, stop_reason=stop, usage=usage, model=self.model, assistant_content=content
        )

    async def structured(self, *, system, prompt, schema, images=None):
        props = schema.get("properties", {})
        if "alt_text" in props:
            return {"alt_text": f"{PREFIX}a photo ({len(images or [])} image seen)"}, Usage(40, 20)
        if "captions" in props:
            return {"captions": [f"{PREFIX}caption {i}" for i in range(1, 4)], "hashtags": ["vyra", "demo"]}, Usage(
                30, 30
            )
        if "ideas" in props:
            return {
                "ideas": [
                    {"title": f"{PREFIX}idea {i}", "description": "Demo idea", "format": "reel", "day": i}
                    for i in range(1, 4)
                ]
            }, Usage(30, 30)
        return {}, Usage()
