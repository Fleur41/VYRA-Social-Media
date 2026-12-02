import logging

from celery import shared_task

from .models import Device

logger = logging.getLogger(__name__)


@shared_task(bind=True, max_retries=3, default_retry_delay=20, acks_late=True)
def send_push(self, user_ids, title, body, data, collapse_key=""):
    from .push import PushMessage, get_provider

    tokens = list(Device.objects.filter(user_id__in=user_ids).values_list("token", flat=True))
    if not tokens:
        return {"sent": 0}
    result = get_provider().send(tokens, PushMessage(title=title, body=body, data=data, collapse_key=collapse_key))
    if result.invalid_tokens:
        Device.objects.filter(token__in=result.invalid_tokens).delete()
    logger.info("push_sent sent=%d failed=%d pruned=%d", result.sent, result.failed, len(result.invalid_tokens))
    return {"sent": result.sent, "failed": result.failed, "pruned": len(result.invalid_tokens)}
