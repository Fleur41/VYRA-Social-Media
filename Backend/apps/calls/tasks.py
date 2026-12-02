from celery import shared_task

from .services import expire_unanswered


@shared_task
def expire_unanswered_calls():
    return expire_unanswered()
