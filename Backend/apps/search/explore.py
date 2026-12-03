"""
Explore: For You, Trending, topic tabs, popular reels and trending hashtags.

Ranking is deliberately simple and explainable (ADR-032):
  score = (1 + likes + 2*comments + 3*reposts) / (age_hours + 2) ** gravity
  x INTEREST_BOOST when the post's hashtags match the person's chosen interests
    (only with personalization on), x FOLLOWED_FACTOR for accounts they already follow
    (For You is for discovery; those posts are in Home).
Then a diversity pass keeps one creator from filling the grid. Every item carries a
short reason ("Because you're interested in #travel") for transparency.

Only public, original posts with media from active, public accounts are eligible;
muted accounts, blocked accounts, hidden posts and the viewer's own posts are left out.
Ranked id lists are cached per person for EXPLORE_CACHE_SECONDS so pages stay stable.
"""

from collections import defaultdict
from datetime import timedelta

from django.conf import settings
from django.core.cache import cache
from django.db.models import Count, Exists, OuterRef
from django.utils import timezone

from apps.posts.models import Post, PostMedia
from apps.social_graph.selectors import following_ids

from .selectors import public_post_filter, searchable_posts

INTEREST_BOOST = 1.6
FOLLOWED_FACTOR = 0.5
AUTHOR_SPACING = 4  # the same creator at most once in any run of this many items
FOR_YOU_GRAVITY, TRENDING_GRAVITY = 1.3, 1.8


def discoverable_posts(viewer):
    has_media = Exists(PostMedia.objects.filter(post=OuterRef("pk")))
    return searchable_posts(viewer).filter(public_post_filter(), has_media).exclude(author=viewer)


def _interests(viewer):
    prefs = getattr(viewer, "settings", None)
    if prefs is None or not prefs.personalization_enabled:
        return set()
    return {str(i).strip().lstrip("#").lower() for i in (prefs.interests or []) if str(i).strip()}


def _candidates(qs, *, since, limit):
    """Recent posts plus the most-liked in the window, as plain rows (no model instances)."""
    fields = ("id", "author_id", "like_count", "comment_count", "repost_count", "created_at")
    qs = qs.filter(created_at__gte=since)
    rows = {r["id"]: r for r in qs.order_by("-created_at").values(*fields)[: limit // 2]}
    rows.update({r["id"]: r for r in qs.order_by("-like_count", "-created_at").values(*fields)[: limit // 2]})
    tags = defaultdict(list)
    through = Post.hashtags.through.objects.filter(post_id__in=list(rows)).values_list("post_id", "hashtag__name")
    for post_id, name in through:
        tags[post_id].append(name)
    for post_id, row in rows.items():
        row["tags"] = sorted(tags[post_id])
    return list(rows.values())


def _score(row, now, gravity):
    engagement = 1 + row["like_count"] + 2 * row["comment_count"] + 3 * row["repost_count"]
    age_hours = max(0.0, (now - row["created_at"]).total_seconds() / 3600)
    return engagement / (age_hours + 2) ** gravity


def diversify(ranked):
    """Greedy re-order: don't repeat a creator within AUTHOR_SPACING items when there's an alternative."""
    pending, out = list(ranked), []
    while pending:
        recent = {r["author_id"] for r in out[-(AUTHOR_SPACING - 1) :]} if AUTHOR_SPACING > 1 else set()
        pick = next((i for i, r in enumerate(pending) if r["author_id"] not in recent), 0)
        out.append(pending.pop(pick))
    return out


def _rank(viewer, rows, *, gravity, personalize, default_reason):
    now = timezone.now()
    interests = _interests(viewer) if personalize else set()
    followed = set(following_ids(viewer)) if personalize else set()
    for row in rows:
        score = _score(row, now, gravity)
        matched = sorted(interests.intersection(row["tags"]))
        if matched:
            score *= INTEREST_BOOST
            row["reason"] = f"Because you're interested in #{matched[0]}"
        else:
            row["reason"] = default_reason
        if row["author_id"] in followed:
            score *= FOLLOWED_FACTOR
            row["reason"] = "From an account you follow"
        row["score"] = score
    return diversify(sorted(rows, key=lambda r: (-r["score"], -r["created_at"].timestamp())))


def _cached(key, refresh, build):
    if not refresh:
        hit = cache.get(key)
        if hit is not None:
            return hit
    value = build()
    cache.set(key, value, settings.EXPLORE_CACHE_SECONDS)
    return value


def _key(kind, viewer, *parts):
    personal = "p" if _interests(viewer) else "n"
    return ":".join(["explore", kind, str(viewer.pk), personal, *map(str, parts)])


def ranked(viewer, kind, *, topic=None, refresh=False):
    """[(post_id, reason)] for kind = for_you | trending | topic | reels."""
    window = timedelta(days=settings.EXPLORE_WINDOW_DAYS)

    def build():
        qs = discoverable_posts(viewer)
        if kind == "trending":
            since, gravity, personalize, reason = (
                timezone.now() - timedelta(hours=settings.TRENDING_WINDOW_HOURS),
                TRENDING_GRAVITY,
                False,
                "Trending now",
            )
        else:
            since, gravity, personalize, reason = timezone.now() - window, FOR_YOU_GRAVITY, True, "Popular on VYRA"
        if kind == "topic":
            qs = qs.filter(
                Exists(Post.hashtags.through.objects.filter(post_id=OuterRef("pk"), hashtag__name__in=topic.hashtags))
            )
            reason = f"Popular in {topic.name}"
        elif kind == "reels":
            qs = qs.filter(kind=Post.Kind.REEL)
            reason = "Popular reel"
        rows = _candidates(qs, since=since, limit=settings.EXPLORE_CANDIDATES)
        return [
            (r["id"], r["reason"])
            for r in _rank(viewer, rows, gravity=gravity, personalize=personalize, default_reason=reason)
        ]

    return _cached(_key(kind, viewer, topic.slug if topic else ""), refresh, build)


# --- trending hashtags ------------------------------------------------------------------
def trending_hashtags(limit=20):
    """
    Hashtags used by the most different accounts in the trending window (so one account
    posting 50 times doesn't trend), with their total public post count. Not per person,
    cached for everyone.
    """

    def build():
        since = timezone.now() - timedelta(hours=settings.TRENDING_WINDOW_HOURS)
        through = Post.hashtags.through.objects.filter(public_post_filter("post__"))
        recent = list(
            through.filter(post__created_at__gte=since)
            .values("hashtag_id", "hashtag__name")
            .annotate(accounts=Count("post__author", distinct=True), recent_posts=Count("post", distinct=True))
            .filter(accounts__gte=settings.TRENDING_MIN_ACCOUNTS)
            .order_by("-accounts", "-recent_posts", "hashtag__name")[:limit]
        )
        totals = dict(
            through.filter(hashtag_id__in=[r["hashtag_id"] for r in recent])
            .values("hashtag_id")
            .annotate(total=Count("post", distinct=True))
            .values_list("hashtag_id", "total")
        )
        return [
            {
                "name": r["hashtag__name"],
                "post_count": totals.get(r["hashtag_id"], 0),
                "recent_post_count": r["recent_posts"],
                "account_count": r["accounts"],
            }
            for r in recent
        ]

    return _cached(f"explore:hashtags:{limit}", False, build)


def hashtag_covers(viewer, names):
    """{hashtag: PostMedia} the viewer may see: the most-liked recent visual post per tag, in one query."""
    if not names:
        return {}
    since = timezone.now() - timedelta(days=settings.EXPLORE_WINDOW_DAYS)
    posts = (
        discoverable_posts(viewer)
        .filter(created_at__gte=since)
        .filter(Exists(Post.hashtags.through.objects.filter(post_id=OuterRef("pk"), hashtag__name__in=names)))
        .order_by("-like_count", "-created_at")
        .prefetch_related("media", "hashtags")[:200]
    )
    covers = {}
    for post in posts:
        media = next(iter(post.media.all()), None)
        for tag in post.hashtags.all():
            if tag.name in names and tag.name not in covers and media is not None:
                covers[tag.name] = media
        if len(covers) == len(names):
            break
    return covers
