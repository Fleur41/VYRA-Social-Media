from celery import shared_task
from django.utils import timezone

from .models import MissionEnrollment


@shared_task
def send_mission_reminders():
    """Hourly: opt-in reminders at the user's chosen hour, at most once a day. No private content."""
    from apps.notifications.tasks import send_push

    now = timezone.now()
    due = (
        MissionEnrollment.objects.filter(
            status=MissionEnrollment.Status.ACTIVE, reminders_enabled=True, reminder_hour_utc=now.hour
        )
        .exclude(last_reminded_on=now.date())
        .select_related("template")
        .prefetch_related("progress__step")
    )
    sent = 0
    for enrollment in due:
        nxt = next(
            (p.step for p in sorted(enrollment.progress.all(), key=lambda p: p.step.position) if not p.completed_at),
            None,
        )
        if nxt is None:
            continue
        send_push.delay(
            [str(enrollment.user_id)],
            enrollment.template.title,
            f"Next step: {nxt.title}",
            {"type": "mission_reminder", "enrollment_id": str(enrollment.pk), "channel": "missions"},
            f"mission-{enrollment.pk}",
        )
        enrollment.last_reminded_on = now.date()
        enrollment.save(update_fields=["last_reminded_on"])
        sent += 1
    return sent
