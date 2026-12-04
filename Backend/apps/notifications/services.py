from .models import Notification

# Which UserSettings toggle controls each verb.
_PREFERENCE_FOR_VERB = {
    Notification.Verb.LIKE: "notify_likes",
    Notification.Verb.COMMENT: "notify_comments",
    Notification.Verb.REPLY: "notify_comments",
    Notification.Verb.FOLLOW: "notify_follows",
    Notification.Verb.FOLLOW_REQUEST: "notify_follows",
    Notification.Verb.FOLLOW_ACCEPTED: "notify_follows",
    Notification.Verb.MENTION: "notify_mentions",
    Notification.Verb.COMMENT_MENTION: "notify_mentions",
    Notification.Verb.TAG: "notify_mentions",
    Notification.Verb.TAG_REQUEST: "notify_mentions",
}


def _wants(recipient, verb):
    pref = _PREFERENCE_FOR_VERB.get(verb)
    if not pref:
        return True
    user_settings = getattr(recipient, "settings", None)
    return getattr(user_settings, pref, True) if user_settings else True


def notify(*, recipient, actor, verb, post=None, comment=None):
    """Create a notification unless it's self-inflicted, blocked or muted by preference."""
    from apps.social_graph.selectors import is_blocked_between

    if recipient.pk == actor.pk or is_blocked_between(recipient, actor) or not _wants(recipient, verb):
        return None
    notification = Notification.objects.create(recipient=recipient, actor=actor, verb=verb, post=post, comment=comment)
    from .push.dispatch import notify_social

    notify_social(notification)
    return notification


def withdraw(*, recipient, actor, verbs, post=None):
    """Remove notifications when the action is undone (unlike, unfollow...)."""
    qs = Notification.objects.filter(recipient=recipient, actor=actor, verb__in=verbs)
    if post is not None:
        qs = qs.filter(post=post)
    qs.delete()
