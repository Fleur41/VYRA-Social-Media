from celery import shared_task

from . import services


@shared_task
def lift_expired_suspensions():
    return services.lift_expired_suspensions()


@shared_task
def purge_report_snapshots():
    return services.purge_old_snapshots()
