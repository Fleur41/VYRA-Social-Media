from celery import shared_task

from .services import purge_old_usage


@shared_task
def purge_daily_usage():
    """Delete per-day time-spent totals older than USAGE_RETENTION_DAYS."""
    return purge_old_usage()
