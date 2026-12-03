"""
One AURI turn: quota -> provider -> (tools -> provider)* -> saved reply.

Async so the same code serves the JSON endpoint and the streaming endpoint.
Every DB touch goes through sync_to_async. Logs carry ids and token counts only,
never prompt or reply text.
"""

import asyncio
import logging

from asgiref.sync import sync_to_async
from django.conf import settings
from django.utils import timezone

from . import quotas
from .models import AuriMessage, AuriSession
from .prompts import system_blocks
from .providers import AIFailed, AIUnavailable, Usage, get_provider
from .tools import run_tool, tool_definitions

logger = logging.getLogger(__name__)
M = AuriMessage.Status

REFUSAL_TEXT = "I can't help with that one. I'm happy to help with something else, like ideas, captions or a mission."
FAILED_TEXT = "AURI couldn't finish that reply. Please try again."
TRUNCATED_NOTE = "\n\n(Reply cut short. Ask me to continue.)"


class AuriAgeRestricted(Exception):
    """The account is under AURI_MIN_AGE."""


class AuriDisabled(Exception):
    """The user turned AURI off in settings."""


def _history(session, exclude_id=None):
    """
    Recent text turns, oldest first. Exchanges that failed, were refused or are still
    streaming are dropped whole (the prompt too), so they can't leak into the next turn.
    """
    rows = list(session.messages.exclude(pk=exclude_id).order_by("-created_at")[: settings.AURI_HISTORY_MESSAGES])[::-1]
    kept = []
    for row in rows:
        if row.role == AuriMessage.Role.ASSISTANT and row.status in (M.FAILED, M.REFUSED, M.STREAMING):
            if kept and kept[-1].role == AuriMessage.Role.USER:
                kept.pop()
            continue
        if row.content:
            kept.append(row)
    messages = []
    for row in kept:
        if messages and messages[-1]["role"] == row.role:
            messages[-1]["content"] += "\n\n" + row.content
        else:
            messages.append({"role": row.role, "content": row.content})
    while messages and messages[0]["role"] != "user":
        messages.pop(0)
    return messages


def _begin(user, session, text, retry_of):
    from django.conf import settings

    from apps.accounts.age import meets

    if not meets(user, settings.AURI_MIN_AGE):
        raise AuriAgeRestricted()
    prefs = getattr(user, "settings", None)
    if prefs is not None and not prefs.auri_enabled:
        raise AuriDisabled()
    provider = get_provider()  # AIUnavailable -> 503 before anything is counted or stored
    quotas.check_and_count_request(user)
    if retry_of is None:
        user_msg = AuriMessage.objects.create(session=session, role=AuriMessage.Role.USER, content=text)
    else:
        user_msg = retry_of
    reply = AuriMessage.objects.create(
        session=session,
        role=AuriMessage.Role.ASSISTANT,
        status=M.STREAMING,
        provider=provider.name,
        model=provider.model,
    )
    if not session.title:
        session.title = user_msg.content[:60]
    session.last_message_at = timezone.now()
    session.save(update_fields=["title", "last_message_at", "updated_at"])
    messages = _history(session, exclude_id=reply.pk)
    return provider, user_msg, reply, messages, system_blocks(user)


def _finish(user, reply, text, status, usage, model, request_id):
    reply.content = text
    reply.status = status
    reply.input_tokens = usage.input_tokens + usage.cache_read_tokens + usage.cache_write_tokens
    reply.output_tokens = usage.output_tokens
    if model:
        reply.model = model
    reply.request_id = request_id[:100]
    reply.save()
    quotas.record_tokens(user, usage)
    logger.info(
        "auri_turn session=%s message=%s status=%s in=%d out=%d cache_read=%d",
        reply.session_id,
        reply.pk,
        status,
        reply.input_tokens,
        usage.output_tokens,
        usage.cache_read_tokens,
    )
    return reply


async def run_turn(user, session: AuriSession, text: str, *, retry_of=None, on_event=None):
    """
    Returns (user_message, assistant_message, actions).
    on_event(kind, data) receives 'delta' text chunks and 'action' drafts as they happen.
    Raises AIUnavailable, QuotaExceeded, BudgetExhausted, AuriDisabled before any reply is created.
    """
    provider, user_msg, reply, messages, system = await sync_to_async(_begin)(user, session, text, retry_of)
    ctx = {"user": user, "session": session, "message": reply, "actions": []}
    total = Usage()
    parts, status, model, request_id = [], M.COMPLETE, "", ""

    async def on_text(chunk):
        parts.append(chunk)
        if on_event:
            await on_event("delta", {"text": chunk})

    try:
        for _round in range(settings.AURI_MAX_TOOL_ROUNDS + 1):
            turn = await provider.converse(system=system, messages=messages, tools=tool_definitions(), on_text=on_text)
            for field in ("input_tokens", "output_tokens", "cache_read_tokens", "cache_write_tokens"):
                setattr(total, field, getattr(total, field) + getattr(turn.usage, field))
            model, request_id = turn.model, turn.request_id
            if turn.stop_reason == "refusal":
                status, parts = M.REFUSED, [REFUSAL_TEXT]
                break
            if turn.stop_reason == "max_tokens":
                # Never run tools from a cut-off response: their input may be incomplete.
                status = M.TRUNCATED
                parts.append(TRUNCATED_NOTE)
                break
            if turn.stop_reason != "tool_use" or not turn.tool_calls:
                break
            if _round == settings.AURI_MAX_TOOL_ROUNDS:
                break  # tool budget spent; keep whatever text we have
            results = []
            for call in turn.tool_calls:
                if call.input is None:
                    results.append((call.id, '{"error": "INVALID_JSON: tool input could not be parsed."}', True))
                    continue
                content, is_error = await sync_to_async(run_tool)(ctx, call.name, call.input)
                results.append((call.id, content, is_error))
            for action in ctx["actions"][len(ctx.setdefault("_sent", [])) :]:
                ctx["_sent"].append(action)
                if on_event:
                    from .serializers import AuriActionSerializer

                    await on_event("action", AuriActionSerializer(action).data)
            messages = [
                *messages,
                {"role": "assistant", "content": turn.assistant_content},
                provider.tool_result_message(results),
            ]
            if parts and not parts[-1].endswith(("\n", " ")):
                parts.append("\n\n")
    except asyncio.CancelledError:
        # The user pressed stop (closed the stream): keep what was written so far.
        await asyncio.shield(sync_to_async(_finish)(user, reply, "".join(parts), M.STOPPED, total, model, request_id))
        raise
    except (AIFailed, AIUnavailable) as exc:
        logger.warning("auri_turn_failed session=%s message=%s error=%s", session.pk, reply.pk, type(exc).__name__)
        await sync_to_async(_finish)(user, reply, "".join(parts) or FAILED_TEXT, M.FAILED, total, model, request_id)
        return user_msg, reply, ctx["actions"]

    text_out = "".join(parts).strip() or ("I've prepared that for you to review." if ctx["actions"] else "")
    await sync_to_async(_finish)(user, reply, text_out, status, total, model, request_id)
    return user_msg, reply, ctx["actions"]
