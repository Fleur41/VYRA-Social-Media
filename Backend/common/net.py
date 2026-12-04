"""The client's IP address, trusting X-Forwarded-For only as far as our own proxies."""

from django.conf import settings


def client_ip(request):
    """
    With TRUSTED_PROXY_COUNT=0 (direct connections) this is REMOTE_ADDR and X-Forwarded-For is
    ignored, because anyone can send that header. Behind N proxies it's the address the outermost
    of them saw: the Nth entry from the right, the same rule DRF's throttles use (NUM_PROXIES).
    """
    if request is None:
        return None
    remote = request.META.get("REMOTE_ADDR")
    proxies = settings.TRUSTED_PROXY_COUNT
    forwarded = request.META.get("HTTP_X_FORWARDED_FOR", "")
    if proxies <= 0 or not forwarded:
        return remote
    addrs = [a.strip() for a in forwarded.split(",") if a.strip()]
    return addrs[-min(proxies, len(addrs))] if addrs else remote
