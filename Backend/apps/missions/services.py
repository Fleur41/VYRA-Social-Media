from datetime import timedelta

from django.db import IntegrityError, transaction
from django.utils import timezone
from rest_framework.exceptions import NotFound, ValidationError

from common.exceptions import Conflict

from .models import MissionEnrollment, MissionStep, MissionTemplate, PointsEntry, StepProgress

E = MissionEnrollment.Status


def get_template(slug):
    template = MissionTemplate.objects.filter(slug=slug, is_active=True).first()
    if template is None:
        raise NotFound("Mission not found.")
    return template


@transaction.atomic
def join(user, template, *, reminders_enabled=False, reminder_hour_utc=18):
    try:
        with transaction.atomic():
            enrollment = MissionEnrollment.objects.create(
                user=user,
                template=template,
                due_at=timezone.now() + timedelta(days=template.duration_days),
                reminders_enabled=reminders_enabled,
                reminder_hour_utc=reminder_hour_utc,
            )
    except IntegrityError as exc:
        raise Conflict("You're already on this mission.") from exc
    StepProgress.objects.bulk_create([StepProgress(enrollment=enrollment, step=step) for step in template.steps.all()])
    return enrollment


def _set_status(enrollment, allowed_from, new_status):
    if enrollment.status not in allowed_from:
        raise Conflict(f"This mission is {enrollment.status}.")
    enrollment.status = new_status
    enrollment.save(update_fields=["status", "updated_at"])
    return enrollment


def pause(enrollment):
    return _set_status(enrollment, {E.ACTIVE}, E.PAUSED)


def resume(enrollment):
    return _set_status(enrollment, {E.PAUSED}, E.ACTIVE)


def cancel(enrollment):
    return _set_status(enrollment, {E.ACTIVE, E.PAUSED}, E.CANCELLED)


def _maybe_complete(enrollment):
    if enrollment.status == E.COMPLETED or enrollment.progress.filter(completed_at__isnull=True).exists():
        return
    enrollment.status = E.COMPLETED
    enrollment.completed_at = timezone.now()
    enrollment.save(update_fields=["status", "completed_at", "updated_at"])
    _reward(enrollment)
    from apps.notifications.models import Notification
    from apps.notifications.services import notify

    notify(
        recipient=enrollment.user, actor=None, verb=Notification.Verb.MISSION_COMPLETED, mission_enrollment=enrollment
    )


def _reward(enrollment):
    """Credit the mission's points, once per person and mission (see PointsEntry)."""
    points = enrollment.template.reward_points
    if not points:
        return None
    entry, _ = PointsEntry.objects.get_or_create(
        user=enrollment.user, template=enrollment.template, defaults={"enrollment": enrollment, "points": points}
    )
    return entry


def points_total(user):
    from django.db.models import Sum

    return PointsEntry.objects.filter(user=user).aggregate(total=Sum("points"))["total"] or 0


@transaction.atomic
def complete_manual_step(enrollment, step_id):
    if enrollment.status != E.ACTIVE:
        raise Conflict("Resume this mission to make progress.")
    progress = enrollment.progress.select_related("step").filter(step_id=step_id).first()
    if progress is None:
        raise NotFound("Step not found.")
    if progress.step.kind != MissionStep.Kind.MANUAL:
        # Automatic steps are confirmed by real activity, never self-reported.
        raise ValidationError({"detail": "This step completes automatically when you do it in VYRA."})
    if progress.completed_at is None:
        progress.count = progress.step.target_count
        progress.completed_at = timezone.now()
        progress.save(update_fields=["count", "completed_at"])
        _maybe_complete(enrollment)
    return enrollment


@transaction.atomic
def record_activity(user, kind, occurred_at=None):
    """Called from signals when the user really did something (published, followed...)."""
    occurred_at = occurred_at or timezone.now()
    rows = (
        StepProgress.objects.select_for_update(of=("self",))
        .select_related("step", "enrollment")
        .filter(
            enrollment__user=user,
            enrollment__status=E.ACTIVE,
            enrollment__created_at__lte=occurred_at,  # only activity after joining counts
            step__kind=kind,
            completed_at__isnull=True,
        )
    )
    touched = set()
    for progress in rows:
        progress.count += 1
        if progress.count >= progress.step.target_count:
            progress.completed_at = occurred_at
        progress.save(update_fields=["count", "completed_at"])
        touched.add(progress.enrollment)
    for enrollment in touched:
        _maybe_complete(enrollment)


def suggested_for(user, limit=5):
    """Interest-matched if the user opted into personalization; otherwise the default order."""
    prefs = getattr(user, "settings", None)
    open_ids = MissionEnrollment.objects.filter(user=user, status__in=[E.ACTIVE, E.PAUSED, E.COMPLETED]).values(
        "template_id"
    )
    templates = list(MissionTemplate.objects.filter(is_active=True).exclude(pk__in=open_ids))
    personalized = bool(prefs and prefs.personalization_enabled and prefs.interests)
    reasons = {}
    if personalized:
        interests = {i.lower() for i in prefs.interests}
        for t in templates:
            matched = sorted(interests & {tag.lower() for tag in t.interest_tags})
            reasons[t.pk] = matched
        templates.sort(key=lambda t: (-len(reasons[t.pk]), t.position))
    return templates[:limit], personalized, reasons
