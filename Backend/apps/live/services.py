import logging
import uuid
from datetime import timedelta

from django.conf import settings
from django.db import IntegrityError, transaction
from django.db.models import F
from django.db.models.functions import Greatest
from django.utils import timezone
from rest_framework.exceptions import NotFound, PermissionDenied, ValidationError

from apps.communities.selectors import is_active_member
from common.exceptions import Conflict

from . import events
from .models import LiveComment, LiveReminder, LiveSession, LiveViewer
from .providers import get_provider
from .selectors import watchable_sessions

logger = logging.getLogger(__name__)
ROOM_PREFIX = "vyra-"
S, A, E = LiveSession.Status, LiveSession.Audience, LiveSession.EndReason


def _require_host(user, session):
    if session.host_id != user.pk:
        raise PermissionDenied("Only the host can do that.")


def _too_soon_to_remind(when, now):
    """Someone who sets a time or a reminder this late doesn't need telling a minute later."""
    return when is not None and when <= now + timedelta(minutes=settings.LIVE_REMINDER_LEAD_MINUTES)


def create_session(host, *, title, audience=A.PUBLIC, community=None, scheduled_for=None, chat_enabled=True):
    from apps.accounts.age import meets

    if not meets(host, settings.LIVE_MIN_AGE):
        raise PermissionDenied(f"You need to be at least {settings.LIVE_MIN_AGE} to go live.")
    if audience == A.COMMUNITY:
        if community is None:
            raise ValidationError({"community": ["Choose the community this live is for."]})
        if not is_active_member(host, community):
            raise PermissionDenied("Join this community before going live in it.")
    elif community is not None:
        raise ValidationError({"community": ["Only community lives belong to a community."]})
    now = timezone.now()
    return LiveSession.objects.create(
        host=host,
        host_reminded_at=now if _too_soon_to_remind(scheduled_for, now) else None,
        title=title,
        audience=audience,
        community=community,
        scheduled_for=scheduled_for,
        chat_enabled=chat_enabled,
        room_name=f"{ROOM_PREFIX}{uuid.uuid4().hex}",
    )


@transaction.atomic
def update_session(user, session, **fields):
    _require_host(user, session)
    session = LiveSession.objects.select_for_update().get(pk=session.pk)
    if session.status == S.ENDED:
        raise Conflict("This live has ended.")
    if "scheduled_for" in fields and session.status != S.SCHEDULED:
        raise Conflict("This live has already started.")
    moved = "scheduled_for" in fields and fields["scheduled_for"] != session.scheduled_for
    for name, value in fields.items():
        setattr(session, name, value)
    if moved:
        # Those reminded of the old time are reminded of the new one too.
        now = timezone.now()
        session.host_reminded_at = now if _too_soon_to_remind(session.scheduled_for, now) else None
        LiveReminder.objects.filter(session=session, reminded_at__isnull=False).update(reminded_at=None)
    session.save(update_fields=[*fields, "host_reminded_at", "updated_at"])
    events.session_updated(session)
    return session


def add_reminder(user, session):
    if session.host_id == user.pk:
        raise ValidationError({"detail": "It's your live: you're reminded of it anyway."})
    if session.status != S.SCHEDULED or session.scheduled_for is None:
        raise Conflict("Only a planned live can be reminded of.")
    now = timezone.now()
    LiveReminder.objects.get_or_create(
        session=session,
        user=user,
        defaults={"reminded_at": now if _too_soon_to_remind(session.scheduled_for, now) else None},
    )


def remove_reminder(user, session):
    LiveReminder.objects.filter(session=session, user=user).delete()


def cancel_session(user, session):
    _require_host(user, session)
    if session.status != S.SCHEDULED:
        raise Conflict("Only a live that hasn't started can be cancelled. End it instead.")
    session.delete()


@transaction.atomic
def start(user, session):
    """Go live. The provider is asked for credentials first, so a misconfigured server changes nothing."""
    _require_host(user, session)
    session = LiveSession.objects.select_for_update().get(pk=session.pk)
    if session.status == S.ENDED:
        raise Conflict("This live has ended. Start a new one.")
    # A planned live can start long after it was set up: the host may have left or been removed since.
    if session.audience == A.COMMUNITY and (
        session.community.is_suspended or not is_active_member(user, session.community)
    ):
        raise PermissionDenied("Only members of the community can go live in it.")
    provider = get_provider()
    creds = provider.join_credentials(session.room_name, user.pk, user.username, can_publish=True)
    if session.status == S.SCHEDULED:
        session.status, session.started_at, session.provider = S.LIVE, timezone.now(), provider.name
        try:
            with transaction.atomic():
                session.save(update_fields=["status", "started_at", "provider", "updated_at"])
        except IntegrityError as exc:
            raise Conflict("You're already live. End that live first.") from exc
        events.session_updated(session)
        from .tasks import notify_live_started

        sid = str(session.pk)
        transaction.on_commit(lambda: notify_live_started.delay(sid))
    return session, creds


def _end(session, reason):
    now = timezone.now()
    session.status, session.ended_at, session.end_reason, session.viewer_count = S.ENDED, now, reason, 0
    session.save(update_fields=["status", "ended_at", "end_reason", "viewer_count", "updated_at"])
    LiveViewer.objects.filter(session=session, left_at__isnull=True).update(left_at=now)
    LiveReminder.objects.filter(session=session).delete()
    from .notifications import retract

    retract(session)
    room = session.room_name
    transaction.on_commit(lambda: _provider_call("end_room", room))


def _provider_call(method, *args):
    """Room admin calls after commit. Never fatal: the provider may have been switched off since."""
    try:
        getattr(get_provider(), method)(*args)
    except Exception:  # noqa: BLE001
        logger.warning("live_provider_call_failed method=%s", method)


def enforce_access(provider, room, identity):
    """
    Someone connected to the media server: disconnect them unless they may be there right now.
    Returns False if that was needed and failed, so the caller can ask for a retry.
    """
    if not room.startswith(ROOM_PREFIX):
        return True
    session = LiveSession.objects.filter(room_name=room).first()
    if session is None or session.status != S.LIVE:
        logger.warning("live_stale_room_closed room=%s", room)
        return provider.end_room(room)
    if identity == str(session.host_id):
        return True
    viewer = LiveViewer.objects.filter(session=session, user_id=_uuid(identity), user__is_active=True).first()
    if viewer and watchable_sessions(viewer.user).filter(pk=session.pk).exists():
        return True
    logger.warning("live_participant_refused room=%s", room)
    return provider.remove_participant(room, identity)


def _uuid(value):
    try:
        return uuid.UUID(value)
    except ValueError:
        return None


@transaction.atomic
def end(user, session, reason=E.HOST):
    if reason == E.HOST:
        _require_host(user, session)
    session = LiveSession.objects.select_for_update().get(pk=session.pk)
    if session.status == S.ENDED:
        return session
    if session.status == S.SCHEDULED:
        reason = E.NOT_STARTED
    recipients = events.audience(session)  # before viewers are marked as left
    _end(session, reason)
    events.session_updated(session, recipients)
    return session


@transaction.atomic
def join(user, session):
    if session.status != S.LIVE:
        raise Conflict("This live isn't on air." if session.status == S.SCHEDULED else "This live has ended.")
    if session.host_id == user.pk:
        raise ValidationError({"detail": "Use start to rejoin your own live as the host."})
    creds = get_provider().join_credentials(session.room_name, user.pk, user.username, can_publish=False)
    viewer, created = LiveViewer.objects.get_or_create(session=session, user=user)
    if created or viewer.left_at is not None:
        if not created:
            viewer.left_at = None
            viewer.save(update_fields=["left_at", "updated_at"])
        LiveSession.objects.filter(pk=session.pk).update(
            viewer_count=F("viewer_count") + 1, peak_viewers=Greatest("peak_viewers", F("viewer_count") + 1)
        )
    session.refresh_from_db()
    return session, creds


@transaction.atomic
def leave(user, session):
    updated = LiveViewer.objects.filter(session=session, user=user, left_at__isnull=True).update(left_at=timezone.now())
    if updated:
        LiveSession.objects.filter(pk=session.pk, viewer_count__gt=0).update(viewer_count=F("viewer_count") - 1)


@transaction.atomic
def remove_viewer(user, session, username):
    _require_host(user, session)
    viewer = LiveViewer.objects.filter(session=session, user__username__iexact=username).select_related("user").first()
    if viewer is None:
        raise NotFound("That person isn't watching.")
    if not viewer.is_removed:
        was_watching = viewer.left_at is None
        viewer.is_removed, viewer.left_at = True, viewer.left_at or timezone.now()
        viewer.save(update_fields=["is_removed", "left_at", "updated_at"])
        if was_watching:
            LiveSession.objects.filter(pk=session.pk, viewer_count__gt=0).update(viewer_count=F("viewer_count") - 1)
        room, identity = session.room_name, viewer.user_id
        transaction.on_commit(lambda: _provider_call("remove_participant", room, identity))
        events.viewer_removed(session, viewer.user_id)
    return viewer


def post_comment(user, session, body):
    if session.status != S.LIVE:
        raise Conflict("Chat opens when the live starts.")
    if not session.chat_enabled:
        raise PermissionDenied("The host turned chat off.")
    from apps.antispam.checks import screen

    screen(user, body, "live_comment")
    comment = LiveComment.objects.create(session=session, author=user, body=body)
    events.comment_posted(comment)
    return comment


def delete_comment(user, comment):
    if user.pk not in (comment.author_id, comment.session.host_id):
        raise PermissionDenied("Only the author or the host can delete a comment.")
    if comment.removed_at is None:
        comment.removed_at = timezone.now()
        comment.save(update_fields=["removed_at", "updated_at"])
        events.comment_removed(comment)


def end_stale_sessions(now=None):
    """End lives past LIVE_MAX_HOURS and scheduled lives that never started (a day after their slot)."""
    now = now or timezone.now()
    ended = 0
    too_long = LiveSession.objects.filter(status=S.LIVE, started_at__lt=now - timedelta(hours=settings.LIVE_MAX_HOURS))
    abandoned = LiveSession.objects.filter(status=S.SCHEDULED, created_at__lt=now - timedelta(days=1)).exclude(
        scheduled_for__gte=now - timedelta(days=1)
    )
    for qs, reason in ((too_long, E.TIMEOUT), (abandoned, E.NOT_STARTED)):
        for pk in qs.values_list("pk", flat=True):
            with transaction.atomic():
                session = LiveSession.objects.select_for_update().get(pk=pk)
                if session.status != S.ENDED:
                    recipients = events.audience(session)
                    _end(session, reason)
                    events.session_updated(session, recipients)
                    ended += 1
    return ended


def purge_old_chat(now=None):
    cutoff = (now or timezone.now()) - timedelta(days=settings.LIVE_CHAT_RETENTION_DAYS)
    return LiveComment.objects.filter(session__status=S.ENDED, session__ended_at__lt=cutoff).delete()[0]
