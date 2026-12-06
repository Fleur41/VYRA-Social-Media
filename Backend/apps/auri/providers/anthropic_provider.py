"""
Claude via the official Anthropic SDK.

Env: AURI_PROVIDER=anthropic, ANTHROPIC_API_KEY (secret; server-side only, never in the app),
AURI_MODEL (default claude-opus-5-5), AURI_EFFORT, AURI_MAX_OUTPUT_TOKENS, AURI_TIMEOUT_SECONDS.
"""

import json
import logging

import anthropic
from django.conf import settings

from .base import AIFailed, AIProvider, AIUnavailable, ProviderTurn, ToolCall, Usage

logger = logging.getLogger(__name__)
FALLBACK_BETA = "server-side-fallback-2026-07-01"


def _usage(u) -> Usage:
    return Usage(
        input_tokens=getattr(u, "input_tokens", 0) or 0,
        output_tokens=getattr(u, "output_tokens", 0) or 0,
        cache_read_tokens=getattr(u, "cache_read_input_tokens", 0) or 0,
        cache_write_tokens=getattr(u, "cache_creation_input_tokens", 0) or 0,
    )


class AnthropicProvider(AIProvider):
    name = "anthropic"

    def __init__(self, client=None):
        if client is None:
            if not settings.ANTHROPIC_API_KEY:
                raise AIUnavailable("ANTHROPIC_API_KEY is not set.")
            client = anthropic.AsyncAnthropic(
                api_key=settings.ANTHROPIC_API_KEY,
                timeout=anthropic.Timeout(settings.AURI_TIMEOUT_SECONDS, connect=5.0),
                max_retries=2,  # SDK retries 408/409/429/5xx and connection errors with backoff
            )
        self.client = client
        self.model = settings.AURI_MODEL

    def _request(self, **kwargs):
        params = {
            "model": self.model,
            "max_tokens": settings.AURI_MAX_OUTPUT_TOKENS,
            "output_config": {"effort": settings.AURI_EFFORT},
            "cache_control": {"type": "ephemeral"},  # caches the conversation prefix between turns
            **kwargs,
        }
        if settings.AURI_REFUSAL_FALLBACK:
            # If the model declines on a policy classifier, the API retries on a suitable model.
            params["betas"] = [FALLBACK_BETA]
            params["fallbacks"] = "default"
        return params

    async def converse(self, *, system, messages, tools, on_text=None):
        try:
            async with self.client.beta.messages.stream(
                **self._request(system=system, messages=messages, tools=tools)
            ) as stream:
                if on_text is not None:
                    async for text in stream.text_stream:
                        await on_text(text)
                message = await stream.get_final_message()
        except anthropic.AuthenticationError as exc:
            logger.error("auri_provider_auth_failed")
            raise AIUnavailable("The AI provider rejected our credentials.") from exc
        except (anthropic.APITimeoutError, anthropic.APIConnectionError) as exc:
            logger.warning("auri_provider_unreachable error=%s", type(exc).__name__)
            raise AIFailed("The AI provider did not respond in time.") from exc
        except anthropic.RateLimitError as exc:
            logger.warning("auri_provider_rate_limited")
            raise AIFailed("The AI provider is busy.") from exc
        except anthropic.APIStatusError as exc:
            logger.warning("auri_provider_error status=%s request_id=%s", exc.status_code, exc.request_id)
            raise AIFailed("The AI provider returned an error.") from exc

        text_parts, calls = [], []
        for block in message.content:
            if block.type == "text":
                text_parts.append(block.text)
            elif block.type == "tool_use":
                tool_input = block.input if isinstance(block.input, dict) else None
                calls.append(
                    ToolCall(id=block.id, name=block.name, input=tool_input, raw_input=json.dumps(block.input))
                )
        stop_details = getattr(message, "stop_details", None)
        return ProviderTurn(
            text="".join(text_parts),
            tool_calls=calls,
            stop_reason=message.stop_reason or "end_turn",
            usage=_usage(message.usage),
            model=message.model,
            request_id=getattr(message, "_request_id", "") or "",
            # Sent back unchanged so thinking and tool_use blocks stay valid within the turn.
            assistant_content=[b.to_dict() for b in message.content],
            refusal_category=getattr(stop_details, "category", None) if stop_details else None,
        )

    async def structured(self, *, system, prompt, schema, images=None):
        content = prompt
        if images:
            import base64

            content = [
                {
                    "type": "image",
                    "source": {"type": "base64", "media_type": media_type, "data": base64.b64encode(data).decode()},
                }
                for media_type, data in images
            ] + [{"type": "text", "text": prompt}]
        try:
            message = await self.client.beta.messages.create(
                **self._request(
                    system=system,
                    messages=[{"role": "user", "content": content}],
                    output_config={"effort": settings.AURI_EFFORT, "format": {"type": "json_schema", "schema": schema}},
                )
            )
        except anthropic.AuthenticationError as exc:
            raise AIUnavailable("The AI provider rejected our credentials.") from exc
        except anthropic.APIError as exc:
            logger.warning("auri_structured_failed error=%s", type(exc).__name__)
            raise AIFailed("The AI provider returned an error.") from exc
        if message.stop_reason == "refusal":
            raise AIFailed("AURI can't help with that request.")
        text = next((b.text for b in message.content if b.type == "text"), "")
        try:
            return json.loads(text), _usage(message.usage)
        except json.JSONDecodeError as exc:
            raise AIFailed("The AI provider returned an unreadable answer.") from exc
