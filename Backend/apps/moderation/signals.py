from django.dispatch import receiver

from apps.opportunities.signals import held_for_review

from .models import Report


@receiver(held_for_review)
def queue_held_opportunity(sender, opportunity, flags, **kwargs):
    """Listings held by the automatic scam check go to the staff queue (dismiss = publish)."""
    from .services import file_automatic_report

    file_automatic_report(
        Report.TargetType.OPPORTUNITY, opportunity, Report.Reason.SCAM, "Automatic check: " + ", ".join(flags)
    )
