import logging

from celery import shared_task

from .models import Device

logger = logging.getLogger(__name__)


@shared_task(bind=True, max_retries=3, default_retry_delay=20, acks_late=True)
def send_push(self, user_ids, title, body, data, collapse_key="", ttl_seconds=None, android_only=False):
    """`android_only`: for messages the app acts on without showing them, which other platforms would show."""
    from .push import PushMessage, get_provider

    android, others = [], []
    for token, platform in Device.objects.filter(user_id__in=user_ids).values_list("token", "platform"):
        (android if platform == Device.Platform.ANDROID else others).append(token)
    if android_only:
        others = []
    if not android and not others:
        return {"sent": 0}
    provider = get_provider()
    sent, failed, invalid = 0, 0, []
    for tokens, data_only in ((android, True), (others, False)):
        if tokens:
            message = PushMessage(
                title=title,
                body=body,
                data=data,
                collapse_key=collapse_key,
                data_only=data_only,
                ttl_seconds=ttl_seconds,
            )
            result = provider.send(tokens, message)
            sent, failed = sent + result.sent, failed + result.failed
            invalid += result.invalid_tokens
    if invalid:
        Device.objects.filter(token__in=invalid).delete()
    logger.info("push_sent sent=%d failed=%d pruned=%d", sent, failed, len(invalid))
    return {"sent": sent, "failed": failed, "pruned": len(invalid)}
