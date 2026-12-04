"""
Shared ranking primitives for Home, Reels and Explore (ADR-032, ADR-034).

Principles from the product brief: relevance + recency + diversity + safety, not
engagement maximisation. Engagement is log-scaled so a viral post can't bury everything;
personal signals (interests, your own activity) are used only with personalization on,
only since your last reset, and every item explains itself.
"""

import math
from collections import defaultdict
from datetime import timedelta

from django.conf import settings
from django.core.cache import cache
from django.db.models import Count
from django.utils import timezone

ACTIVITY_DAYS = 30  # how far back your likes/comments/saves count towards affinity
STRONG_AFFINITY = 3  # interactions with an author before the reason says "you often interact"


# --- personal signals ---------------------------------------------------------------------
def prefs(viewer):
    return getattr(viewer, "settings", None)


def personalized(viewer):
    p = prefs(viewer)
    return bool(p and p.personalization_enabled)


def interests(viewer):
    if not personalized(viewer):
        return set()
    return {str(i).strip().lstrip("#").lower() for i in (prefs(viewer).interests or []) if str(i).strip()}


def activity_since(viewer):
    since = timezone.now() - timedelta(days=ACTIVITY_DAYS)
    reset = getattr(prefs(viewer), "recommendations_reset_at", None)
    return max(since, reset) if reset else since


def author_activity(viewer):
    """
    {author_id: {"interactions": n, "hidden": n}} from your own likes, comments, saves and
    'Not interested' since your last reset. Empty when personalization is off.
    """
    if not personalized(viewer):
        return {}
    from apps.interactions.models import Bookmark, Comment, Like, PostHide

    since = activity_since(viewer)
    out = defaultdict(lambda: {"interactions": 0, "hidden": 0})
    weighted = ((Like, "user", 1), (Bookmark, "user", 2), (Comment, "author", 2))
    for model, owner, weight in weighted:
        rows = (
            model.objects.filter(**{owner: viewer}, created_at__gte=since)
            .exclude(post__author=viewer)
            .values("post__author")
            .annotate(n=Count("id"))
        )
        for r in rows:
            out[r["post__author"]]["interactions"] += weight * r["n"]
    for r in PostHide.objects.filter(user=viewer, created_at__gte=since).values("post__author").annotate(n=Count("id")):
        out[r["post__author"]]["hidden"] += r["n"]
    return dict(out)


def affinity(activity, author_id):
    """1.0 for no history, up to ~2.5x for people you engage with; 'Not interested' halves it."""
    a = activity.get(author_id)
    if not a:
        return 1.0
    value = 1 + 0.5 * math.log1p(a["interactions"])
    return value * (0.5 if a["hidden"] else 1.0)


# --- candidates and scores ------------------------------------------------------------------
ROW_FIELDS = ("id", "author_id", "author__username", "like_count", "comment_count", "repost_count", "created_at")


def candidate_rows(qs, *, limit, since=None, popular_too=True):
    """Recent posts (plus, optionally, the most-liked) as plain dicts with their hashtags."""
    from apps.posts.models import Post

    if since is not None:
        qs = qs.filter(created_at__gte=since)
    half = limit // 2 if popular_too else limit
    rows = {r["id"]: r for r in qs.order_by("-created_at").values(*ROW_FIELDS)[:half]}
    if popular_too:
        rows.update({r["id"]: r for r in qs.order_by("-like_count", "-created_at").values(*ROW_FIELDS)[:half]})
    tags = defaultdict(list)
    for post_id, name in Post.hashtags.through.objects.filter(post_id__in=list(rows)).values_list(
        "post_id", "hashtag__name"
    ):
        tags[post_id].append(name)
    for post_id, row in rows.items():
        row["tags"] = sorted(tags[post_id])
    return list(rows.values())


def age_hours(row, now):
    return max(0.0, (now - row["created_at"]).total_seconds() / 3600)


def engagement(row):
    return 1 + row["like_count"] + 2 * row["comment_count"] + 3 * row["repost_count"]


def hot_score(row, now, gravity):
    """Popularity that decays with age: for discovery surfaces (Explore, Reels)."""
    return engagement(row) / (age_hours(row, now) + 2) ** gravity


def quality(row):
    """Log-scaled engagement: matters a little, never dominates (Home)."""
    return 1 + 0.25 * math.log1p(engagement(row) - 1)


def seen(viewer, rows):
    """Ids among the candidates the viewer saw recently (apps/insights): ranked lower, never hidden."""
    from apps.insights.services import seen_ids

    return seen_ids(viewer, [r["id"] for r in rows])


def matched_interest(row, wanted):
    hits = sorted(wanted.intersection(row["tags"]))
    return hits[0] if hits else None


def diversify(ranked, spacing=4):
    """Greedy re-order: don't repeat a creator within `spacing` items when there's an alternative."""
    pending, out = list(ranked), []
    while pending:
        pick = 0
        # Try the full window first, then shrink it, so with few creators we still avoid back-to-back.
        for window in range(spacing - 1, 0, -1):
            recent = {r["author_id"] for r in out[-window:]}
            found = next((i for i, r in enumerate(pending) if r["author_id"] not in recent), None)
            if found is not None:
                pick = found
                break
        out.append(pending.pop(pick))
    return out


def by_score(rows):
    return sorted(rows, key=lambda r: (-r["score"], -r["created_at"].timestamp()))


# --- caching ------------------------------------------------------------------------------
def _version(viewer):
    return cache.get(f"rank:v:{viewer.pk}", 0)


def bump_version(user_id):
    """Invalidate every cached ranking for a person (reset, settings change)."""
    key = f"rank:v:{user_id}"
    cache.add(key, 0, None)
    try:
        cache.incr(key)
    except ValueError:
        cache.set(key, 1, None)


def cache_key(kind, viewer, *parts):
    mode = "p" if personalized(viewer) else "n"
    return ":".join(["rank", kind, str(viewer.pk), str(_version(viewer)), mode, *map(str, parts)])


def cached(key, refresh, build, seconds=None):
    if not refresh:
        hit = cache.get(key)
        if hit is not None:
            return hit
    value = build()
    cache.set(key, value, seconds or settings.EXPLORE_CACHE_SECONDS)
    return value
