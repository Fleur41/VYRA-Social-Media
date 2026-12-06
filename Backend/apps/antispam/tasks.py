from celery import shared_task

from .checks import purge_old_signals


@shared_task
def purge_spam_signals():
    return purge_old_signals()
