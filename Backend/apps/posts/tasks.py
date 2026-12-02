from datetime import timedelta

from celery import shared_task
from django.utils import timezone

from .models import PostMedia


@shared_task
def cleanup_orphan_media(max_age_hours=24):
    """Delete uploads that were never attached to a post."""
    cutoff = timezone.now() - timedelta(hours=max_age_hours)
    stale = PostMedia.objects.filter(post__isnull=True, created_at__lt=cutoff)
    count = 0
    for media in stale.iterator():
        media.delete()  # post_delete signal removes the file
        count += 1
    return count
