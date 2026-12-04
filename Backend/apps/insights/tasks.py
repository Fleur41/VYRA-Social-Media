from celery import shared_task

from .services import purge_old_views


@shared_task
def purge_post_views():
    """Delete who-viewed-what older than VIEW_RETENTION_DAYS (counts on posts stay)."""
    return purge_old_views()
