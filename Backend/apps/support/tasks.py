from celery import shared_task

from .services import purge_closed


@shared_task
def purge_closed_problem_reports():
    """Delete closed problem reports (and screenshots) older than SUPPORT_RETENTION_DAYS."""
    return purge_closed()
