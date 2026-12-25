"""
"@host is live now": followers (or community members, for a community live) who could watch it,
haven't muted or blocked the host and haven't turned live notifications off, and whoever asked to be
reminded of this live. Sent once, when a live first starts; the notifications are deleted when it ends.

Reminders before a planned live go to its host and to those who asked, as a push only.
"""

from datetime import timedelta

from django.conf import settings
from django.contrib.auth import get_user_model
from django.utils import timezone

from .models import LiveReminder, LiveSession

User = get_user_model()
A, S = LiveSession.Audience, LiveSession.Status
BATCH = 1000


def _circle(session):
    """Ids of the host's followers, or of the community's members."""
    from apps.communities.models import Membership
    from apps.social_graph.models import Follow

    if session.audience == A.COMMUNITY:
        if session.community is None or session.community.is_suspended:
            return []
        return Membership.objects.filter(community=session.community, status=Membership.Status.ACTIVE).values_list(
            "user_id", flat=True
        )
    return Follow.objects.filter(following=session.host, status=Follow.Status.ACCEPTED).values_list(
        "follower_id", flat=True
    )


def _reachable(session, candidates):
    from apps.social_graph.models import Block, Mute

    host = session.host_id
    muted_host = Mute.objects.filter(muted_id=host).values_list("muter_id", flat=True)
    blocked = set(Block.objects.filter(blocker_id=host).values_list("blocked_id", flat=True)) | set(
        Block.objects.filter(blocked_id=host).values_list("blocker_id", flat=True)
    )
    return (
        User.objects.filter(pk__in=candidates, is_active=True)
        .exclude(pk=host)
        .exclude(pk__in=muted_host)
        .exclude(pk__in=blocked)
    )


def reminder_ids(session, **filters):
    """Those who asked to be reminded and can still watch. They asked for this live, whatever their settings."""
    asked = LiveReminder.objects.filter(session=session, **filters)
    if session.audience != A.PUBLIC or session.host.is_private:
        asked = asked.filter(user_id__in=_circle(session))
    return list(_reachable(session, asked.values("user_id")).values_list("pk", flat=True))


def audience_ids(session):
    told = _reachable(session, _circle(session)).exclude(settings__notify_live=False).values_list("pk", flat=True)
    return list({*told, *reminder_ids(session)})


def remind(now=None):
    """Every minute: one push to the host and to those who asked, LIVE_REMINDER_LEAD_MINUTES before the time."""
    from apps.communities.selectors import is_active_member
    from apps.notifications.push.dispatch import notify_live_reminder

    now = now or timezone.now()
    soon = LiveSession.objects.filter(
        status=S.SCHEDULED,
        scheduled_for__gt=now,
        scheduled_for__lte=now + timedelta(minutes=settings.LIVE_REMINDER_LEAD_MINUTES),
        host__is_active=True,
    ).select_related("host", "community")
    sent = 0
    for session in soon:
        if session.audience == A.COMMUNITY and (
            session.community.is_suspended or not is_active_member(session.host, session.community)
        ):
            continue  # it can't start
        # Marked first, so a run that overlaps with this one doesn't send it twice.
        if LiveSession.objects.filter(pk=session.pk, host_reminded_at__isnull=True).update(host_reminded_at=now):
            notify_live_reminder([session.host_id], session, is_host=True)
            sent += 1
        ids = reminder_ids(session, reminded_at__isnull=True)
        if ids:
            LiveReminder.objects.filter(session=session, user_id__in=ids).update(reminded_at=now)
            notify_live_reminder(ids, session, is_host=False)
            sent += len(ids)
    return sent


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
