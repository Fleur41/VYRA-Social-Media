from celery import shared_task

from . import services


@shared_task
def end_stale_lives():
    return services.end_stale_sessions()


@shared_task
def purge_live_chat():
    return services.purge_old_chat()
