from celery import shared_task
from django.utils import timezone

from .models import Story


@shared_task
def purge_expired_stories():
    """Delete expired stories and their media (runs every 15 minutes via beat)."""
    count = 0
    for story in Story.objects.filter(expires_at__lte=timezone.now()).iterator():
        story.delete()  # signal removes the file
        count += 1
    return count
