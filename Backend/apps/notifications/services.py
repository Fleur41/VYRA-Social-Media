from .models import Notification

V = Notification.Verb
TARGETS = (
    "post",
    "comment",
    "story",
    "community",
    "community_post",
    "live_session",
    "opportunity",
    "mission_enrollment",
)

# Which UserSettings toggle controls each verb.
_PREFERENCE_FOR_VERB = {
    V.LIKE: "notify_likes",
    V.STORY_REACTION: "notify_likes",
    V.COMMENT_LIKE: "notify_likes",
    V.COMMENT: "notify_comments",
    V.REPLY: "notify_comments",
    V.FOLLOW: "notify_follows",
    V.FOLLOW_REQUEST: "notify_follows",
    V.FOLLOW_ACCEPTED: "notify_follows",
    V.MENTION: "notify_mentions",
    V.COMMENT_MENTION: "notify_mentions",
    V.TAG: "notify_mentions",
    V.TAG_REQUEST: "notify_mentions",
    V.COMMUNITY_JOIN_REQUEST: "notify_communities",
    V.COMMUNITY_JOIN_APPROVED: "notify_communities",
    V.COMMUNITY_COMMENT: "notify_communities",
    V.LIVE_STARTED: "notify_live",
    V.OPPORTUNITY_RESPONSE: "notify_opportunities",
    V.MISSION_COMPLETED: "notify_missions",
}


def preference_for(verb):
    return _PREFERENCE_FOR_VERB.get(verb)


def _wants(recipient, verb):
    pref = preference_for(verb)
    if not pref:
        return True
    user_settings = getattr(recipient, "settings", None)
    return getattr(user_settings, pref, True) if user_settings else True


def notify(*, recipient, actor, verb, **targets):
    """
    Create a notification (and its push) unless it's self-inflicted, between blocked people or
    turned off in settings. `actor` is None for VYRA's own notifications. `targets` are the
    TARGETS foreign keys (post=..., community=...).
    """
    from apps.social_graph.selectors import is_blocked_between

    unknown = set(targets) - set(TARGETS)
    if unknown:
        raise TypeError(f"Unknown notification targets: {sorted(unknown)}")
    if actor is not None and (recipient.pk == actor.pk or is_blocked_between(recipient, actor)):
        return None
    if not _wants(recipient, verb):
        return None
    notification = Notification.objects.create(recipient=recipient, actor=actor, verb=verb, **targets)
    from .push.dispatch import notify_social

    notify_social(notification)
    return notification


def withdraw(*, verbs, recipient=None, actor=None, **targets):
    """Remove notifications when the action is undone (unlike, unfollow, request handled...)."""
    qs = Notification.objects.filter(verb__in=verbs, **targets)
    if recipient is not None:
        qs = qs.filter(recipient=recipient)
    if actor is not None:
        qs = qs.filter(actor=actor)
    qs.delete()
