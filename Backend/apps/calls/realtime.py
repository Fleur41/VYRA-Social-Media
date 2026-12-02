"""
WebRTC signaling relay. The server checks that both peers are in the same live
call, then forwards the SDP/ICE blob untouched. Nothing is stored.

client -> {"action": "call.signal", "call_id": "...", "to": "<user id>",
           "signal": "offer" | "answer" | "ice_candidate", "payload": {...}}
peer   <- {"type": "call.signal", "data": {"call_id", "from", "signal", "payload"}}
"""

import json
import uuid

from channels.db import database_sync_to_async

from apps.realtime.consumers import register_action
from apps.realtime.events import user_group

from .models import CallParticipant, CallSession

SIGNALS = {"offer", "answer", "ice_candidate"}
MAX_PAYLOAD_BYTES = 64 * 1024


@database_sync_to_async
def _can_signal(user, call_id, to_user_id):
    live = CallSession.objects.filter(pk=call_id, status__in=[CallSession.Status.RINGING, CallSession.Status.ACTIVE])
    if not live.exists():
        return False
    states = dict(
        CallParticipant.objects.filter(call_id=call_id, user_id__in=[user.pk, to_user_id]).values_list(
            "user_id", "state"
        )
    )
    me, peer = states.get(user.pk), states.get(to_user_id)
    active = {CallParticipant.State.JOINED, CallParticipant.State.INVITED}
    return me == CallParticipant.State.JOINED and peer in active and user.pk != to_user_id


@register_action("call.signal")
async def call_signal(consumer, content):
    signal, payload = content.get("signal"), content.get("payload")
    error = None
    if signal not in SIGNALS or not isinstance(payload, dict):
        error = "invalid_signal"
    elif len(json.dumps(payload)) > MAX_PAYLOAD_BYTES:
        error = "payload_too_large"
    else:
        try:
            call_id, to = uuid.UUID(str(content.get("call_id"))), uuid.UUID(str(content.get("to")))
            allowed = await _can_signal(consumer.user, call_id, to)
        except (ValueError, TypeError):
            allowed = False
        if not allowed:
            error = "not_in_call"
    if error:
        await consumer.send_json({"type": "error", "data": {"code": error, "action": "call.signal"}})
        return
    await consumer.channel_layer.group_send(
        user_group(to),
        {
            "type": "vyra.event",
            "event": "call.signal",
            "data": {"call_id": str(call_id), "from": str(consumer.user.pk), "signal": signal, "payload": payload},
        },
    )
