"""Decide who gets a push and with what (privacy-safe) text, then queue it."""

from django.db import transaction
from django.utils import timezone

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
    Notification.Verb.COMMENT_LIKE: "@{actor} liked your comment",
    Notification.Verb.REPOST: "@{actor} reposted your post",
    Notification.Verb.MENTION: "@{actor} mentioned you in a post",
    Notification.Verb.COMMENT_MENTION: "@{actor} mentioned you in a comment",
    Notification.Verb.TAG: "@{actor} tagged you in a post",
    Notification.Verb.TAG_REQUEST: "@{actor} wants to tag you in a post",
    Notification.Verb.STORY_REACTION: "@{actor} reacted to your story",
    Notification.Verb.COMMUNITY_JOIN_REQUEST: "@{actor} asked to join {community}",
    Notification.Verb.COMMUNITY_JOIN_APPROVED: "You're in! Your request to join {community} was approved",
    Notification.Verb.COMMUNITY_COMMENT: "@{actor} commented on your post in {community}",
    Notification.Verb.LIVE_STARTED: "@{actor} is live now",
    Notification.Verb.OPPORTUNITY_RESPONSE: "@{actor} is interested in your listing",
    Notification.Verb.MISSION_COMPLETED: "Mission complete: {mission}",
}
# Ids the app needs to open the right screen (never content).
_DATA_IDS = (
    "post_id",
    "comment_id",
    "story_id",
    "community_id",
    "community_post_id",
    "live_session_id",
    "opportunity_id",
    "mission_enrollment_id",
)


def _queue(user_ids, title, body, data, collapse_key="", ttl_seconds=None):
    from apps.notifications.tasks import send_push

    user_ids = [str(u) for u in user_ids]
    if user_ids:
        transaction.on_commit(lambda: send_push.delay(user_ids, title, body, data, collapse_key, ttl_seconds))


def notify_social(notification):
    """Push for an in-app notification (preferences were already checked when it was created)."""
    text = _SOCIAL_TEXT.get(notification.verb)
    if not text:
        return
    data = {"type": notification.verb, "notification_id": str(notification.pk), "channel": CHANNEL_SOCIAL}
    for key in _DATA_IDS:
        if getattr(notification, key):
            data[key] = str(getattr(notification, key))
    if notification.community_id:
        # The app opens a community by its address, like a link.
        data["community_slug"] = notification.community.slug
    # The names too, so the app can write the text in its own language.
    fields = _text_fields(notification)
    data |= {key: value for key, value in fields.items() if value}
    _queue([notification.recipient_id], "VYRA", text.format(**fields), data)


def _text_fields(n):
    # Names people chose to publish (community names, staff-written mission titles); never post or chat text.
    return {
        "actor": n.actor.username if n.actor_id else "",
        "community": n.community.name if n.community_id else "",
        "mission": n.mission_enrollment.template.title if n.mission_enrollment_id else "",
    }


def notify_many(user_ids, verb, actor, **ids):
    """One push to many people for a bulk notification (going live). Text has only the username."""
    data = {"type": verb, "channel": CHANNEL_SOCIAL, "actor": actor.username, **{k: str(v) for k, v in ids.items()}}
    text = _SOCIAL_TEXT[verb].format(actor=actor.username, community="", mission="")
    for start in range(0, len(user_ids), 500):
        _queue(user_ids[start : start + 500], "VYRA", text, data)


def notify_live_reminder(user_ids, session, *, is_host):
    """A planned live starts soon. Text has only the username; the app shows the time in the phone's own zone."""
    data = {
        "type": "live_reminder",
        "channel": "general",
        "live_session_id": str(session.pk),
        "starts_at": session.scheduled_for.isoformat(),
    }
    if is_host:
        text = "Your live starts soon"
    else:
        data["actor"] = session.host.username
        text = f"@{session.host.username}'s live starts soon"
    # A phone that was off until after the start gets nothing late.
    ttl = max(60, int((session.scheduled_for - timezone.now()).total_seconds()))
    for start in range(0, len(user_ids), 500):
        _queue(user_ids[start : start + 500], "VYRA", text, data, f"live-{session.pk}", ttl)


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
    base = {
        "type": "message",
        "conversation_id": str(conversation.pk),
        "channel": CHANNEL_MESSAGES,
        "actor": sender,
    }
    if conversation.kind == Conversation.Kind.GROUP:
        title, body = conversation.title or "Group chat", f"New message from @{sender}"
        base["group"] = title
    else:
        title, body = "VYRA", f"New message from @{sender}"
    _queue(active, title, body, base, collapse_key=f"conv-{conversation.pk}")
    _queue(requests, "VYRA", f"@{sender} wants to send you a message", {**base, "type": "message_request"})
