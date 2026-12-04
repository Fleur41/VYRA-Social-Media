from celery import shared_task
from django.core.management import call_command


@shared_task
def flush_expired_tokens():
    """Remove expired refresh tokens from the blacklist tables (daily via beat)."""
    call_command("flushexpiredtokens")


@shared_task
def purge_old_sessions():
    """Forget sign-in sessions signed out or unused for SESSION_RETENTION_DAYS."""
    from .sessions import purge_old

    return purge_old()
