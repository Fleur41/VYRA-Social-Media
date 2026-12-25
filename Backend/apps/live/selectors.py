from datetime import timedelta

from django.db.models import Exists, OuterRef, Q
from django.utils import timezone
from rest_framework.exceptions import NotFound

from apps.communities.models import Membership
from apps.social_graph.selectors import blocked_user_ids, following_ids

from .models import LiveReminder, LiveSession, LiveViewer

A = LiveSession.Audience


def watchable_sessions(viewer):
    """Sessions the viewer may see: the same audience rules as posts, plus community lives for members."""
    member_of = Membership.objects.filter(user=viewer, status=Membership.Status.ACTIVE).values("community_id")
    following = following_ids(viewer)
    audience_ok = (
        Q(host=viewer)
        | Q(audience=A.PUBLIC, host__is_private=False)
        | Q(audience__in=[A.PUBLIC, A.FOLLOWERS], host_id__in=following)
        | Q(audience=A.COMMUNITY, community_id__in=member_of, community__is_suspended=False)
    )
    removed = LiveViewer.objects.filter(session=OuterRef("pk"), user=viewer, is_removed=True)
    return (
        LiveSession.objects.filter(audience_ok, host__is_active=True)
        .exclude(host_id__in=blocked_user_ids(viewer))
        .exclude(Exists(removed))
        .select_related("host", "community")
        .annotate(viewer_remind=Exists(LiveReminder.objects.filter(session=OuterRef("pk"), user=viewer)))
    )


def planned_sessions(viewer):
    """
    Lives with a time set, for "coming up". Others stop seeing one an hour after its time, and one
    whose host is no longer in the community. A live without a time is only being set up.
    """
    host_is_member = Membership.objects.filter(
        user=OuterRef("host"), community=OuterRef("community"), status=Membership.Status.ACTIVE
    )
    return watchable_sessions(viewer).filter(
        Q(host=viewer)
        | Q(scheduled_for__gte=timezone.now() - timedelta(hours=1))
        & (~Q(audience=A.COMMUNITY) | Exists(host_is_member)),
        status=LiveSession.Status.SCHEDULED,
        scheduled_for__isnull=False,
    )


def get_session(viewer, session_id):
    session = watchable_sessions(viewer).filter(pk=session_id).first()
    if session is None:
        raise NotFound("Live not found.")
    return session


def current_viewer_ids(session):
    return list(
        LiveViewer.objects.filter(session=session, left_at__isnull=True, is_removed=False).values_list(
            "user_id", flat=True
        )
    )
