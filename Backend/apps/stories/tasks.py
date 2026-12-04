from celery import shared_task
from django.utils import timezone

from .models import Story


def purgeable_stories():
    """
    Expired stories that aren't in a highlight, whose author doesn't keep a story archive and
    that aren't waiting on a moderator (a reported story is kept as evidence until it's decided).
    """
    from apps.moderation.models import Report

    waiting = [Report.Status.OPEN, Report.Status.REVIEWING]
    return (
        Story.objects.filter(expires_at__lte=timezone.now())
        .exclude(highlight_items__isnull=False)
        .exclude(author__settings__archive_stories=True)
        .exclude(reports__status__in=waiting)
    )


@shared_task
def purge_expired_stories():
    """Delete expired stories and their media (runs every 15 minutes via beat)."""
    count = 0
    for story in purgeable_stories().iterator():
        story.delete()  # signal removes the file
        count += 1
    return count
