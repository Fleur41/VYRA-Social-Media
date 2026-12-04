"""
"@host is live now": followers (or community members, for a community live) who could watch it,
haven't muted or blocked the host and haven't turned live notifications off. Sent once, when a
live first starts; the notifications are deleted when it ends.
"""

from django.contrib.auth import get_user_model

from .models import LiveSession

User = get_user_model()
A, S = LiveSession.Audience, LiveSession.Status
BATCH = 1000


def audience_ids(session):
    from apps.communities.models import Membership
    from apps.social_graph.models import Block, Follow, Mute

    if session.audience == A.COMMUNITY:
        if session.community is None or session.community.is_suspended:
            return []
        candidates = Membership.objects.filter(
            community=session.community, status=Membership.Status.ACTIVE
        ).values_list("user_id", flat=True)
    else:
        candidates = Follow.objects.filter(following=session.host, status=Follow.Status.ACCEPTED).values_list(
            "follower_id", flat=True
        )
    host = session.host_id
    muted_host = Mute.objects.filter(muted_id=host).values_list("muter_id", flat=True)
    blocked = set(Block.objects.filter(blocker_id=host).values_list("blocked_id", flat=True)) | set(
        Block.objects.filter(blocked_id=host).values_list("blocker_id", flat=True)
    )
    ids = (
        User.objects.filter(pk__in=candidates, is_active=True)
        .exclude(pk=host)
        .exclude(pk__in=muted_host)
        .exclude(settings__notify_live=False)
        .values_list("pk", flat=True)
    )
    return [i for i in ids if i not in blocked]


def announce(session_id):
    from apps.notifications.models import Notification
    from apps.notifications.push.dispatch import notify_many

    session = LiveSession.objects.select_related("host", "community").filter(pk=session_id, status=S.LIVE).first()
    if session is None:  # already over
        return 0
    if Notification.objects.filter(live_session=session, verb=Notification.Verb.LIVE_STARTED).exists():
        return 0  # a retry
    ids = audience_ids(session)
    for start in range(0, len(ids), BATCH):
        Notification.objects.bulk_create(
            [
                Notification(
                    recipient_id=uid,
                    actor=session.host,
                    verb=Notification.Verb.LIVE_STARTED,
                    live_session=session,
                    community=session.community,
                )
                for uid in ids[start : start + BATCH]
            ]
        )
    notify_many(ids, Notification.Verb.LIVE_STARTED, session.host, live_session_id=session.pk)
    return len(ids)


def retract(session):
    """The live ended: its "is live now" notifications would only lead to an ended screen."""
    from apps.notifications.models import Notification

    Notification.objects.filter(live_session=session, verb=Notification.Verb.LIVE_STARTED).delete()
