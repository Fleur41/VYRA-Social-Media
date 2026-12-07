from datetime import timedelta

from celery import shared_task

from . import counters, rollup
from .timeutil import today


@shared_task
def flush_counters():
    return counters.flush()


@shared_task
def rollup_yesterday():
    return rollup.run(today() - timedelta(days=1))
