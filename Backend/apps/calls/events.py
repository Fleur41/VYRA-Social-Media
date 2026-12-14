from django.conf import settings
from django.db import transaction

from apps.realtime.events import send_to_users


def _data(call):
    from .serializers import CallSerializer

    return CallSerializer(call).data


def _participant_ids(call):
    return list(call.participants.values_list("user_id", flat=True))


def call_incoming(call, invited_memberships, caller):
    """Ring invitees on any open socket, plus a push (no content: just who's calling)."""
    data = _data(call)
    invited = [m.user_id for m in invited_memberships]
    send_to_users(invited, "call.incoming", data)
    if invited:
        from apps.notifications.tasks import send_push

        what = "video" if call.kind == "video" else "voice"
        payload = {
            "type": "call",
            "call_id": str(call.pk),
            "conversation_id": str(call.conversation_id),
            "kind": call.kind,
            "actor": caller.username,
            "channel": "calls",
        }
        ids = [str(u) for u in invited]
        # A phone that comes back online after the ringing stopped shouldn't ring.
        ttl = settings.CALL_RING_SECONDS
        transaction.on_commit(
            lambda: send_push.delay(
                ids,
                "VYRA",
                f"Incoming {what} call from @{caller.username}",
                payload,
                f"call-{call.pk}",
                ttl_seconds=ttl,
            )
        )


def _stop_ringing(call, user_ids):
    """Their phones may be ringing in the background for this call. Android only: it shows nothing."""
    from apps.notifications.tasks import send_push

    ids = [str(u) for u in user_ids]
    if not ids:
        return
    payload = {"type": "call_ringing_stopped", "call_id": str(call.pk), "channel": "calls"}
    transaction.on_commit(
        lambda: send_push.delay(
            ids, "VYRA", "", payload, f"call-{call.pk}", ttl_seconds=settings.CALL_RING_SECONDS, android_only=True
        )
    )


def call_updated(call, answered_by=None):
    """[answered_by]: who just answered or declined, so their other phones stop ringing."""
    call.refresh_from_db()
    send_to_users(_participant_ids(call), "call.updated", _data(call))
    if not call.is_live and call.answered_at is None:
        # Nobody answered: everyone who was called.
        _stop_ringing(call, [u for u in _participant_ids(call) if u != call.initiator_id])
    elif answered_by is not None:
        _stop_ringing(call, [answered_by.pk])
