from celery import shared_task

from . import services


@shared_task
def end_stale_lives():
    return services.end_stale_sessions()


@shared_task
def purge_live_chat():
    return services.purge_old_chat()


@shared_task
def send_live_reminders():
    from .notifications import remind

    return remind()


@shared_task
def notify_live_started(session_id):
    """Fan out "@host is live now" after the live starts. See notifications.live_audience."""
    from .notifications import announce

    return announce(session_id)
