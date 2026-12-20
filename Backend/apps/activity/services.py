from datetime import timedelta

from django.conf import settings
from django.db import transaction
from django.utils import timezone
from rest_framework.exceptions import ValidationError

from .models import DailyUsage

MAX_BULK = 100


@transaction.atomic
def report_usage(user, date, seconds):
    """
    The app sends its running total for a day; we keep the highest value, so retries and
    out-of-order reports are harmless. Only today and yesterday (time zones) are accepted.
    """
    today = timezone.localdate()
    if date > today + timedelta(days=1) or date < today - timedelta(days=2):
        raise ValidationError({"date": ["Report today's or yesterday's usage."]})
    row, _ = DailyUsage.objects.select_for_update().get_or_create(user=user, date=date)
    if seconds > row.seconds:
        row.seconds = seconds
        row.save(update_fields=["seconds", "updated_at"])
    return row


def usage_summary(user, days=7, today=None):
    """`today` is the device's date, which can be a day away from the server's (time zones)."""
    today = today or timezone.localdate()
    since = today - timedelta(days=days - 1)
    rows = {r.date: r.seconds for r in DailyUsage.objects.filter(user=user, date__range=(since, today))}
    series = [
        {"date": since + timedelta(days=i), "seconds": rows.get(since + timedelta(days=i), 0)} for i in range(days)
    ]
    prefs = getattr(user, "settings", None)
    return {
        "today_seconds": rows.get(today, 0),
        "daily_average_seconds": int(sum(d["seconds"] for d in series) / days),
        "days": series,
        "daily_limit_minutes": getattr(prefs, "daily_limit_minutes", None),
        "break_reminder_minutes": getattr(prefs, "break_reminder_minutes", None),
        "total_seconds": sum(d["seconds"] for d in series),
    }


def purge_old_usage():
    cutoff = timezone.localdate() - timedelta(days=settings.USAGE_RETENTION_DAYS)
    deleted, _ = DailyUsage.objects.filter(date__lt=cutoff).delete()
    return deleted


def remove_likes(user, post_ids):
    from apps.interactions.services import unlike
    from apps.posts.models import Post

    removed = 0
    for post in Post.objects.filter(pk__in=list(post_ids)[:MAX_BULK], likes__user=user):
        removed += bool(unlike(user, post))
    return removed


def remove_comments(user, comment_ids):
    from apps.interactions.models import Comment
    from apps.interactions.services import delete_comment

    removed = 0
    for comment in Comment.objects.filter(pk__in=list(comment_ids)[:MAX_BULK], author=user).select_related("post"):
        delete_comment(comment)
        removed += 1
    return removed


def clear_viewed(user):
    """Forget which posts you've seen (feeds stop sinking them). View counts don't change."""
    from apps.insights.models import PostView

    deleted, _ = PostView.objects.filter(viewer=user).delete()
    return deleted
