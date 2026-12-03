from datetime import timedelta

from celery import shared_task
from django.conf import settings
from django.db.models import Q
from django.utils import timezone

from .models import Opportunity, SavedOpportunity


@shared_task
def send_opportunity_reminders():
    """
    Hourly: one opt-in push per saved listing, OPPORTUNITY_REMINDER_LEAD_HOURS
    before its deadline (or its start, when there's no deadline). Title only.
    """
    from apps.notifications.tasks import send_push

    now = timezone.now()
    horizon = now + timedelta(hours=settings.OPPORTUNITY_REMINDER_LEAD_HOURS)
    due_deadline = Q(opportunity__apply_by__gt=now, opportunity__apply_by__lte=horizon)
    due_start = Q(
        opportunity__apply_by__isnull=True, opportunity__starts_at__gt=now, opportunity__starts_at__lte=horizon
    )
    due = SavedOpportunity.objects.filter(
        due_deadline | due_start,
        remind=True,
        reminded_at__isnull=True,
        opportunity__status=Opportunity.Status.OPEN,
        user__is_active=True,
    ).select_related("opportunity")
    sent = 0
    for saved in due:
        opp = saved.opportunity
        what = "Deadline soon" if opp.apply_by else "Starting soon"
        send_push.delay(
            [str(saved.user_id)],
            what,
            opp.title,
            {"type": "opportunity_reminder", "opportunity_id": str(opp.pk), "channel": "opportunities"},
            f"opportunity-{opp.pk}",
        )
        SavedOpportunity.objects.filter(pk=saved.pk).update(reminded_at=now)
        sent += 1
    return sent
