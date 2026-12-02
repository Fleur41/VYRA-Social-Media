from datetime import timedelta

from celery import shared_task
from django.utils import timezone

from .actions import expire_stale
from .models import AuriSession


@shared_task
def expire_auri_actions():
    return expire_stale()


@shared_task
def purge_unsaved_auri_history():
    """Users with 'save AURI history' off: conversations are deleted 24h after last activity."""
    cutoff = timezone.now() - timedelta(hours=24)
    deleted, _ = AuriSession.objects.filter(user__settings__auri_save_history=False, updated_at__lt=cutoff).delete()
    return deleted
