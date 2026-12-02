"""
Cost controls:
- per-user daily request and token limits (AURI_DAILY_REQUESTS, AURI_DAILY_TOKENS)
- a global daily token budget across all users (AURI_GLOBAL_DAILY_TOKENS; 0 = unlimited)
- plus the DRF 'auri' rate throttle on the endpoints
"""

from django.conf import settings
from django.db import IntegrityError, transaction
from django.db.models import F, Sum
from django.utils import timezone
from rest_framework import status
from rest_framework.exceptions import APIException

from .models import AuriUsageDay


class QuotaExceeded(APIException):
    status_code = status.HTTP_429_TOO_MANY_REQUESTS
    default_code = "auri_quota_exceeded"
    default_detail = "You've reached today's AURI limit. It resets at midnight UTC."


class BudgetExhausted(APIException):
    status_code = status.HTTP_503_SERVICE_UNAVAILABLE
    default_code = "auri_budget_exhausted"
    default_detail = "AURI is resting for today. Please try again tomorrow."


def _today():
    return timezone.now().date()


def _row(user):
    try:
        with transaction.atomic():
            row, _ = AuriUsageDay.objects.get_or_create(user=user, day=_today())
    except IntegrityError:
        row = AuriUsageDay.objects.get(user=user, day=_today())
    return row


def usage_for(user):
    row = AuriUsageDay.objects.filter(user=user, day=_today()).first()
    used_requests = row.requests if row else 0
    used_tokens = (row.input_tokens + row.output_tokens) if row else 0
    return {
        "requests_used": used_requests,
        "requests_limit": settings.AURI_DAILY_REQUESTS,
        "tokens_used": used_tokens,
        "tokens_limit": settings.AURI_DAILY_TOKENS,
        "resets_at": timezone.now().replace(hour=0, minute=0, second=0, microsecond=0) + timezone.timedelta(days=1),
    }


def check_and_count_request(user, count=True):
    """Raise if the user (or the service) is over budget; otherwise count this request."""
    budget = settings.AURI_GLOBAL_DAILY_TOKENS
    if budget:
        spent = (
            AuriUsageDay.objects.filter(day=_today()).aggregate(t=Sum(F("input_tokens") + F("output_tokens")))["t"] or 0
        )
        if spent >= budget:
            raise BudgetExhausted()
    row = _row(user)
    if (
        row.requests >= settings.AURI_DAILY_REQUESTS
        or row.input_tokens + row.output_tokens >= settings.AURI_DAILY_TOKENS
    ):
        raise QuotaExceeded()
    if count:
        AuriUsageDay.objects.filter(pk=row.pk).update(requests=F("requests") + 1)


def record_tokens(user, usage):
    """Cache reads/writes count as input: they're billed, at different rates."""
    AuriUsageDay.objects.filter(user=user, day=_today()).update(
        input_tokens=F("input_tokens") + usage.input_tokens + usage.cache_read_tokens + usage.cache_write_tokens,
        output_tokens=F("output_tokens") + usage.output_tokens,
    )
