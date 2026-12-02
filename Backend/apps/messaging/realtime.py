"""WebSocket actions for messaging (registered on the shared VyraConsumer)."""

from channels.db import database_sync_to_async

from apps.realtime.consumers import register_action
from apps.realtime.events import user_group

from .models import Membership


@database_sync_to_async
def _typing_recipients(user, conversation_id):
    is_member = Membership.objects.filter(
        conversation_id=conversation_id, user=user, status=Membership.Status.ACTIVE
    ).exists()
    if not is_member:
        return None
    return [
        str(uid)
        for uid in Membership.objects.filter(conversation_id=conversation_id, status=Membership.Status.ACTIVE)
        .exclude(user=user)
        .values_list("user_id", flat=True)
    ]


@register_action("typing")
async def typing(consumer, content):
    """Ephemeral 'is typing' indicator. Not stored."""
    conversation_id = str(content.get("conversation_id", ""))
    try:
        recipients = await _typing_recipients(consumer.user, conversation_id)
    except Exception:  # noqa: BLE001 - malformed UUID etc.
        recipients = None
    if recipients is None:
        await consumer.send_json({"type": "error", "data": {"code": "not_a_member", "action": "typing"}})
        return
    payload = {
        "conversation_id": conversation_id,
        "user_id": str(consumer.user.pk),
        "is_typing": bool(content.get("is_typing", True)),
    }
    for uid in recipients:
        await consumer.channel_layer.group_send(
            user_group(uid), {"type": "vyra.event", "event": "typing", "data": payload}
        )
