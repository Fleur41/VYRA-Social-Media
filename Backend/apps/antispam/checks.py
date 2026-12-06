"""
Automatic anti-spam checks (ADR-045), run before anything people write is saved: posts, comments,
messages, community posts and comments, live chat and opportunity listings.

They only look at the text being written plus small counters in the cache, so they're cheap and
need no outside service. They don't read anyone's other messages. When a check stops a write the
person gets a clear 400 `looks_like_spam`, a SpamSignal row records the rule (not the text), and
someone stopped many times in a day is reported to the moderation queue automatically.

Staff are exempt. Every limit is a setting (ANTISPAM_*); ANTISPAM_ENABLED=false turns it all off.
"""

import contextvars
import hashlib
import re
from datetime import timedelta

from django.conf import settings
from django.core.cache import cache
from django.utils import timezone
from rest_framework import status
from rest_framework.exceptions import APIException

from .models import BlockedTerm, SpamSignal

R = SpamSignal.Rule
LINK_RE = re.compile(r"(https?://|www\.)\S+|\b[a-z0-9-]+\.(com|net|org|io|xyz|top|click|link|ly|me|co)\b", re.I)
MENTION_RE = re.compile(r"(?<![\w@])@[a-z0-9._]{3,30}", re.I)
TERMS_CACHE_KEY = "antispam:terms"

MESSAGES = {
    R.REPEATED: "You've sent the same text several times. Try writing something new.",
    R.TOO_MANY_LINKS: "That's too many links for one message.",
    R.NEW_ACCOUNT_LINKS: "New accounts can share only a few links at first. Try again later.",
    R.TOO_MANY_MENTIONS: "That's too many mentions at once.",
    R.BLOCKED_TERM: "This contains something that isn't allowed on VYRA.",
}


class LooksLikeSpam(APIException):
    status_code = status.HTTP_400_BAD_REQUEST
    default_code = "looks_like_spam"

    def __init__(self, rule):
        self.rule = rule
        super().__init__(MESSAGES[rule], code="looks_like_spam")


def _normalise(text):
    return re.sub(r"\s+", " ", text.strip().lower())


def _blocked_terms():
    terms = cache.get(TERMS_CACHE_KEY)
    if terms is None:
        terms = list(BlockedTerm.objects.filter(is_active=True).values_list("term", flat=True))
        cache.set(TERMS_CACHE_KEY, terms, 300)
    return terms


def forget_blocked_terms():
    cache.delete(TERMS_CACHE_KEY)


def contains_blocked_term(text):
    lowered = _normalise(text)
    return any(re.search(rf"(?<!\w){re.escape(term)}(?!\w)", lowered) for term in _blocked_terms())


def _bump(key, ttl):
    """Increment a cache counter that expires `ttl` seconds after it was first set."""
    if cache.add(key, 1, ttl):
        return 1
    try:
        return cache.incr(key)
    except ValueError:  # expired between add and incr
        cache.set(key, 1, ttl)
        return 1


def _is_new_account(user):
    joined = getattr(user, "date_joined", None)
    return joined is not None and timezone.now() - joined < timedelta(hours=settings.ANTISPAM_NEW_ACCOUNT_HOURS)


def _rule_for(user, text):
    if contains_blocked_term(text):
        return R.BLOCKED_TERM
    if len(MENTION_RE.findall(text)) > settings.ANTISPAM_MAX_MENTIONS:
        return R.TOO_MANY_MENTIONS
    links = len(LINK_RE.findall(text))
    if links > settings.ANTISPAM_MAX_LINKS:
        return R.TOO_MANY_LINKS
    if links and _is_new_account(user):
        hourly = _bump(f"antispam:newlinks:{user.pk}", 3600)
        if hourly > settings.ANTISPAM_NEW_ACCOUNT_LINKS_PER_HOUR:
            return R.NEW_ACCOUNT_LINKS
    normalised = _normalise(text)
    if len(normalised) >= settings.ANTISPAM_REPEAT_MIN_CHARS:
        digest = hashlib.sha256(normalised.encode()).hexdigest()[:32]
        seen = _bump(f"antispam:repeat:{user.pk}:{digest}", settings.ANTISPAM_REPEAT_WINDOW_SECONDS)
        if seen > settings.ANTISPAM_REPEAT_LIMIT:
            return R.REPEATED
    return None


def _strike(user, surface, rule):
    SpamSignal.objects.create(user=user, surface=surface, rule=rule)
    if _bump(f"antispam:strikes:{user.pk}", 24 * 3600) == settings.ANTISPAM_STRIKES_TO_REPORT:
        _report(user, surface)


def _report(user, surface):
    from apps.moderation.models import Report
    from apps.moderation.services import file_automatic_report

    file_automatic_report(
        Report.TargetType.USER,
        user,
        Report.Reason.SPAM,
        f"Automatic: {settings.ANTISPAM_STRIKES_TO_REPORT} writes stopped by spam checks in 24 hours "
        f"(latest on {surface}). See Spam signals in the admin.",
    )


# Requests run inside a transaction (ATOMIC_REQUESTS) that the 400 rolls back. Signals raised
# inside one are queued here and written by AntispamMiddleware once the view has returned.
_queued = contextvars.ContextVar("antispam_queued", default=None)


def screen(user, text, surface):
    """Raises LooksLikeSpam if `text` shouldn't be saved. Call before creating the object."""
    if not settings.ANTISPAM_ENABLED or not text or user is None or user.is_staff:
        return
    rule = _rule_for(user, text)
    if rule is None:
        return
    queue = _queued.get()
    if queue is not None:
        queue.append((user, surface, rule))
    else:
        _strike(user, surface, rule)  # outside a request (WebSocket consumers, tasks)
    raise LooksLikeSpam(rule)


class AntispamMiddleware:
    def __init__(self, get_response):
        self.get_response = get_response

    def __call__(self, request):
        token = _queued.set([])
        try:
            response = self.get_response(request)
            for user, surface, rule in _queued.get():
                _strike(user, surface, rule)
            return response
        finally:
            _queued.reset(token)


def purge_old_signals():
    cutoff = timezone.now() - timedelta(days=settings.ANTISPAM_SIGNAL_RETENTION_DAYS)
    return SpamSignal.objects.filter(created_at__lt=cutoff).delete()[0]
