"""
Live counters for metrics that have no table to count from (ADR-047).

Counts live in the cache under one key per day, metric and breakdown, and are copied into
DailyMetric by `flush()` every few minutes. Nothing here records who did what.

Active users are counted once per person per day. To know whether someone was already counted,
a marker is kept in the cache under a keyed hash of the day and the account id: it holds no
account id, can't be linked across days, and expires after two days. It's never written to the
database.
"""

import hashlib
import hmac
from datetime import timedelta

from django.conf import settings
from django.core.cache import cache
from django.db.models import F
from django.db.models.functions import Greatest

from .metrics import METRICS, PLATFORMS, dimensions
from .models import DailyMetric
from .timeutil import today

TTL = 3 * 24 * 3600  # long enough to survive a missed flush around midnight


def _key(day, metric, dimension=""):
    return f"analytics:{day.isoformat()}:{metric}:{dimension}"


def _bump(key):
    if cache.add(key, 1, TTL):
        return
    try:
        cache.incr(key)
    except ValueError:  # expired between add and incr
        cache.set(key, 1, TTL)


def count(metric, dimension=""):
    """Add one to today's total (and to a breakdown, if given). Never raises."""
    if not settings.ANALYTICS_ENABLED or metric not in METRICS:
        return
    try:
        day = today()
        _bump(_key(day, metric))
        if dimension and dimension in METRICS[metric].dimensions:
            _bump(_key(day, metric, dimension))
    except Exception:  # analytics must never break the request it's counting
        return


def _marker(day, user_id, platform=""):
    secret = (settings.ANALYTICS_SALT or settings.SECRET_KEY).encode()
    digest = hmac.new(secret, f"{day.isoformat()}:{user_id}:{platform}".encode(), hashlib.sha256)
    return f"analytics:seen:{digest.hexdigest()[:32]}"


def mark_active(user_id, platform=""):
    """Count a person as active today, once overall and once per platform."""
    if not settings.ANALYTICS_ENABLED or user_id is None:
        return
    try:
        day = today()
        if cache.add(_marker(day, user_id), 1, 2 * 24 * 3600):
            _bump(_key(day, "active_users"))
        platform = platform if platform in PLATFORMS else "other"
        if cache.add(_marker(day, user_id, platform), 1, 2 * 24 * 3600):
            _bump(_key(day, "active_users", platform))
    except Exception:
        return


def flush():
    """
    Copy today's and yesterday's counters into DailyMetric. Values only ever go up, so a cache
    restart can't erase what was already saved (it just stops counting until it catches up).
    """
    written = 0
    end = today()
    for day in (end - timedelta(days=1), end):
        for name, metric in METRICS.items():
            if metric.source != "counter":
                continue
            for dimension in dimensions(name):
                value = cache.get(_key(day, name, dimension))
                if not value:
                    continue
                row, created = DailyMetric.objects.get_or_create(
                    date=day, metric=name, dimension=dimension, defaults={"value": value}
                )
                if not created:
                    DailyMetric.objects.filter(pk=row.pk).update(value=Greatest(F("value"), value))
                written += 1
    return written
