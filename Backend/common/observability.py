"""
Error tracking (Sentry, optional) and Prometheus metrics. Both are off unless
configured, and neither ever records request bodies, cookies, tokens or message
text. See docs/OPERATIONS.md.
"""

import hmac
import os
import re
import time

from django.conf import settings
from django.http import Http404, HttpResponse

# Signed tokens live in some URL paths (downloads, exports, websocket ?token=).
_TOKEN_IN_PATH = re.compile(r"/(downloads|exports)/[^/?#]+")


def _scrub_url(url):
    return _TOKEN_IN_PATH.sub(r"/\1/[Filtered]", url.split("?", 1)[0]) if url else url


def scrub_event(event, hint):
    request = event.get("request") or {}
    if "url" in request:
        request["url"] = _scrub_url(request["url"])
    request.pop("data", None)
    request.pop("cookies", None)
    request.pop("query_string", None)
    if "transaction" in event:
        event["transaction"] = _scrub_url(event["transaction"])
    user = event.get("user")
    if user:
        event["user"] = {"id": user.get("id")} if user.get("id") else {}
    return event


def scrub_span(span, hint):
    """Span names and URL attributes can carry signed tokens or query strings."""
    if span.get("name"):
        span["name"] = _scrub_url(span["name"])
    attributes = span.get("attributes") or {}
    for key, value in list(attributes.items()):
        if "query" in key:
            attributes.pop(key)
        elif isinstance(value, str) and ("url" in key or "path" in key or "target" in key):
            attributes[key] = _scrub_url(value)
    return span


def init_sentry(dsn, *, environment, release, traces_sample_rate):
    if not dsn:
        return False
    import sentry_sdk
    from sentry_sdk.integrations.celery import CeleryIntegration
    from sentry_sdk.integrations.django import DjangoIntegration

    sentry_sdk.init(
        dsn=dsn,
        environment=environment,
        release=release or None,
        traces_sample_rate=traces_sample_rate,
        integrations=[DjangoIntegration(), CeleryIntegration()],
        max_request_body_size="never",
        data_collection={
            "user_info": False,
            "cookies": {"mode": "off"},
            "url_query_params": {"mode": "off"},
            "http_headers": {"request": {"mode": "denylist"}},
            "http_bodies": [],
            "gen_ai": {"inputs": False, "outputs": False},  # never AURI prompts or replies
            "database_query_data": False,
            "stack_frame_variables": False,
        },
        before_send=scrub_event,
        before_send_span=scrub_span,
    )
    return True


# --- metrics ---------------------------------------------------------------------

_metrics = None


def _registry():
    """Prometheus objects, created lazily. Multi-process mode when PROMETHEUS_MULTIPROC_DIR is set."""
    global _metrics
    if _metrics is None:
        from prometheus_client import Counter, Histogram

        _metrics = {
            "requests": Counter("vyra_http_requests_total", "HTTP requests", ["method", "route", "status"]),
            "latency": Histogram(
                "vyra_http_request_duration_seconds",
                "HTTP request latency",
                ["method", "route"],
                buckets=(0.025, 0.05, 0.1, 0.25, 0.5, 1, 2.5, 5, 10),
            ),
        }
    return _metrics


class MetricsMiddleware:
    """Counts requests by route name (never by raw path, which holds ids and tokens)."""

    def __init__(self, get_response):
        self.get_response = get_response

    def __call__(self, request):
        if not settings.METRICS_ENABLED:
            return self.get_response(request)
        start = time.perf_counter()
        response = self.get_response(request)
        match = getattr(request, "resolver_match", None)
        route = match.view_name if match and match.view_name else "unmatched"
        m = _registry()
        m["requests"].labels(request.method, route, str(response.status_code)).inc()
        m["latency"].labels(request.method, route).observe(time.perf_counter() - start)
        return response


def metrics_view(request):
    """GET /metrics with `Authorization: Bearer <METRICS_TOKEN>`. 404 when metrics are off."""
    token = settings.METRICS_TOKEN
    if not settings.METRICS_ENABLED or not token:
        raise Http404()
    sent = request.headers.get("Authorization", "").removeprefix("Bearer ").strip()
    if not hmac.compare_digest(sent.encode(), token.encode()):
        raise Http404()
    from prometheus_client import CONTENT_TYPE_LATEST, REGISTRY, CollectorRegistry, generate_latest

    _registry()
    registry = REGISTRY
    if os.environ.get("PROMETHEUS_MULTIPROC_DIR"):
        from prometheus_client import multiprocess

        registry = CollectorRegistry()
        multiprocess.MultiProcessCollector(registry)
    return HttpResponse(generate_latest(registry), content_type=CONTENT_TYPE_LATEST)
