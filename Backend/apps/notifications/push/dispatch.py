"""Decide who gets a push and with what (privacy-safe) text, then queue it."""

from django.db import transaction

from apps.notifications.models import Notification

CHANNEL_MESSAGES = "messages"
CHANNEL_SOCIAL = "social"

_SOCIAL_TEXT = {
    Notification.Verb.FOLLOW: "@{actor} started following you",
    Notification.Verb.FOLLOW_REQUEST: "@{actor} requested to follow you",
    Notification.Verb.FOLLOW_ACCEPTED: "@{actor} accepted your follow request",
    Notification.Verb.LIKE: "@{actor} liked your post",
    Notification.Verb.COMMENT: "@{actor} commented on your post",
    Notification.Verb.REPLY: "@{actor} replied to your comment",
    Notification.Verb.REPOST: "@{actor} reposted your post",
    Notification.Verb.MENTION: "@{actor} mentioned you in a post",
    Notification.Verb.COMMENT_MENTION: "@{actor} mentioned you in a comment",
    Notification.Verb.TAG: "@{actor} tagged you in a post",
    Notification.Verb.TAG_REQUEST: "@{actor} wants to tag you in a post",
}


def _queue(user_ids, title, body, data, collapse_key=""):
    from apps.notifications.tasks import send_push

    user_ids = [str(u) for u in user_ids]
    if user_ids:
        transaction.on_commit(lambda: send_push.delay(user_ids, title, body, data, collapse_key))


def notify_social(notification):
    """Push for an in-app notification (preferences were already checked when it was created)."""
    text = _SOCIAL_TEXT.get(notification.verb)
    if not text:
        return
    data = {"type": notification.verb, "notification_id": str(notification.pk), "channel": CHANNEL_SOCIAL}
    if notification.post_id:
        data["post_id"] = str(notification.post_id)
    _queue([notification.recipient_id], "VYRA", text.format(actor=notification.actor.username), data)


def notify_new_message(message):
    """'New message from @x' to members who haven't muted the chat or turned message pushes off."""
    from apps.messaging.models import Conversation, Membership, Message

    if message.kind == Message.Kind.SYSTEM or message.sender_id is None:
        return
    conversation = message.conversation
    recipients = (
        Membership.objects.filter(conversation=conversation, is_muted=False)
        .filter(status__in=[Membership.Status.ACTIVE, Membership.Status.REQUEST])
        .exclude(user_id=message.sender_id)
        .exclude(user__settings__notify_messages=False)
    )
    active = [m.user_id for m in recipients if m.status == Membership.Status.ACTIVE]
    requests = [m.user_id for m in recipients if m.status == Membership.Status.REQUEST]
    sender = message.sender.username
    base = {"type": "message", "conversation_id": str(conversation.pk), "channel": CHANNEL_MESSAGES}
    if conversation.kind == Conversation.Kind.GROUP:
        title, body = conversation.title or "Group chat", f"New message from @{sender}"
    else:
        title, body = "VYRA", f"New message from @{sender}"
    _queue(active, title, body, base, collapse_key=f"conv-{conversation.pk}")
    _queue(requests, "VYRA", f"@{sender} wants to send you a message", {**base, "type": "message_request"})
