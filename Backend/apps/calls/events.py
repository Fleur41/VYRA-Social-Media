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
            "channel": "calls",
        }
        ids = [str(u) for u in invited]
        transaction.on_commit(
            lambda: send_push.delay(
                ids, "VYRA", f"Incoming {what} call from @{caller.username}", payload, f"call-{call.pk}"
            )
        )


def call_updated(call):
    call.refresh_from_db()
    send_to_users(_participant_ids(call), "call.updated", _data(call))
