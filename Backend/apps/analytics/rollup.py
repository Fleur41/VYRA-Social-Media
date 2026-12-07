"""
The nightly roll-up (ADR-047): counts yesterday's activity from tables that already exist and
stores only the totals. It reads counts and sums, never who did what.
"""

from django.contrib.auth import get_user_model
from django.db.models import Count, Sum

from .metrics import METRICS
from .models import DailyMetric
from .timeutil import day_bounds


def _between(qs, field, start, end):
    return qs.filter(**{f"{field}__gte": start, f"{field}__lt": end})


def _by(qs, field):
    """{value: count} for a breakdown column."""
    return {str(row[field]): row["n"] for row in qs.values(field).annotate(n=Count("pk")).order_by()}


def compute(day):
    """{(metric, dimension): value} for one UTC day."""
    from apps.accounts.models import SecurityEvent
    from apps.antispam.models import SpamSignal
    from apps.auri.models import AuriAction, AuriUsageDay
    from apps.communities.models import Community, CommunityPost
    from apps.downloads.models import DownloadEvent
    from apps.insights.models import PostShare
    from apps.interactions.models import Comment, Like
    from apps.live.models import LiveSession
    from apps.messaging.models import Message
    from apps.moderation.models import Report
    from apps.opportunities.models import Opportunity, OpportunityResponse
    from apps.posts.models import Post
    from apps.social_graph.models import Follow
    from apps.stories.models import Story
    from apps.support.models import ProblemReport

    start, end = day_bounds(day)
    created = lambda model: _between(model.objects.all(), "created_at", start, end)  # noqa: E731
    out = {
        ("signups", ""): _between(get_user_model().objects.all(), "date_joined", start, end).count(),
        ("logins", ""): created(SecurityEvent).filter(event_type=SecurityEvent.Type.LOGIN).count(),
        ("stories_created", ""): created(Story).count(),
        ("comments_created", ""): created(Comment).count(),
        ("likes", ""): created(Like).count(),
        ("follows", ""): created(Follow).count(),
        ("messages_sent", ""): created(Message).exclude(kind=Message.Kind.SYSTEM).count(),
        ("post_shares", ""): created(PostShare).count(),
        ("communities_created", ""): created(Community).count(),
        ("community_posts_created", ""): created(CommunityPost).count(),
        ("opportunities_created", ""): created(Opportunity).count(),
        ("opportunity_responses", ""): created(OpportunityResponse).count(),
        ("lives_started", ""): _between(LiveSession.objects.all(), "started_at", start, end).count(),
        ("reports_filed", ""): created(Report).count(),
        ("spam_writes_stopped", ""): created(SpamSignal).count(),
        ("problem_reports", ""): created(ProblemReport).count(),
        ("auri_actions_confirmed", ""): _between(
            AuriAction.objects.filter(status=AuriAction.Status.CONFIRMED), "decided_at", start, end
        ).count(),
    }

    for metric, qs, field in [
        ("posts_created", created(Post), "kind"),
        ("downloads", created(DownloadEvent), "kind"),
    ]:
        split = _by(qs, field)
        out[(metric, "")] = sum(split.values())
        for dimension in METRICS[metric].dimensions:
            out[(metric, dimension)] = split.get(dimension, 0)

    usage = AuriUsageDay.objects.filter(day=day).aggregate(
        requests=Sum("requests"), input=Sum("input_tokens"), output=Sum("output_tokens")
    )
    out[("auri_requests", "")] = usage["requests"] or 0
    out[("auri_tokens", "input")] = usage["input"] or 0
    out[("auri_tokens", "output")] = usage["output"] or 0
    out[("auri_tokens", "")] = out[("auri_tokens", "input")] + out[("auri_tokens", "output")]
    return out


def run(day):
    """Compute and store one day's roll-up; running it again for the same day overwrites it."""
    values = compute(day)
    for (metric, dimension), value in values.items():
        assert METRICS[metric].source == "rollup", metric
        DailyMetric.objects.update_or_create(date=day, metric=metric, dimension=dimension, defaults={"value": value})
    return len(values)
