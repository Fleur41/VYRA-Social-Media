"""Real-time fan-out of messaging events (after the DB transaction commits)."""

from apps.realtime.events import send_to_users

from .selectors import active_member_ids


def _serialize(message, viewer=None):
    from .serializers import MessageSerializer

    # Serialized once, without a request: attachment URLs are relative paths here.
    return MessageSerializer(message, context={"viewer": viewer or message.sender}).data


def message_created(message):
    member_ids = active_member_ids(message.conversation)
    if message.shared_post_id:
        # Post previews depend on who's looking: serialize per recipient so nobody
        # sees a post they aren't allowed to (null preview = "post unavailable").
        from django.contrib.auth import get_user_model

        for user in get_user_model().objects.filter(pk__in=member_ids):
            send_to_users([user.pk], "message.new", _serialize(message, viewer=user))
    else:
        send_to_users(member_ids, "message.new", _serialize(message))
    from apps.notifications.push.dispatch import notify_new_message

    notify_new_message(message)


def group_changed(message):
    """A system message ("X left"): open apps show it at once, but nobody gets a push for it."""
    send_to_users(active_member_ids(message.conversation), "message.new", _serialize(message))


def message_unsent(message):
    send_to_users(
        active_member_ids(message.conversation),
        "message.unsent",
        {"conversation_id": str(message.conversation_id), "message_id": str(message.pk)},
    )


def reactions_changed(message):
    reactions = [{"user_id": str(r.user_id), "emoji": r.emoji} for r in message.reactions.all()]
    send_to_users(
        active_member_ids(message.conversation),
        "message.reactions",
        {"conversation_id": str(message.conversation_id), "message_id": str(message.pk), "reactions": reactions},
    )


def conversation_read(membership):
    prefs = getattr(membership.user, "settings", None)
    if prefs is not None and not prefs.read_receipts_enabled:
        return  # receipts off: don't tell anyone
    others = [
        uid for uid in active_member_ids(membership.conversation, include_requests=False) if uid != membership.user_id
    ]
    send_to_users(
        others,
        "conversation.read",
        {
            "conversation_id": str(membership.conversation_id),
            "user_id": str(membership.user_id),
            "last_read_at": membership.last_read_at.isoformat(),
        },
    )


def attachment_processed(message):
    """A video attachment finished processing: members can open it now (or it failed)."""
    send_to_users(active_member_ids(message.conversation), "message.updated", _serialize(message))
