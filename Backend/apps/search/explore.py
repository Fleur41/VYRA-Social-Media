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

from datetime import timedelta

from django.conf import settings
from django.db.models import Count, Exists, OuterRef
from django.utils import timezone

from apps.posts.models import Post, PostMedia
from apps.recommendations import ranking as r
from apps.recommendations.ranking import diversify  # noqa: F401  (re-exported for tests)
from apps.social_graph.selectors import following_ids

from .selectors import public_post_filter, searchable_posts

INTEREST_BOOST = 1.6
FOLLOWED_FACTOR = 0.5
SEEN_FACTOR = 0.3
AUTHOR_SPACING = 4  # the same creator at most once in any run of this many items
FOR_YOU_GRAVITY, TRENDING_GRAVITY = 1.3, 1.8


def discoverable_posts(viewer):
    has_media = Exists(PostMedia.objects.filter(post=OuterRef("pk")))
    return searchable_posts(viewer).filter(public_post_filter(), has_media).exclude(author=viewer)


def _rank(viewer, rows, *, gravity, personalize, default_reason):
    now = timezone.now()
    wanted = r.interests(viewer) if personalize else set()
    followed = set(following_ids(viewer)) if personalize else set()
    already = r.seen(viewer, rows)
    for row in rows:
        score = r.hot_score(row, now, gravity)
        if row["id"] in already:
            score *= SEEN_FACTOR
        tag = r.matched_interest(row, wanted)
        if tag:
            score *= INTEREST_BOOST
            row["reason"] = f"Because you're interested in #{tag}"
        else:
            row["reason"] = default_reason
        if row["author_id"] in followed:
            score *= FOLLOWED_FACTOR
            row["reason"] = "From an account you follow"
        row["score"] = score
    return r.diversify(r.by_score(rows), spacing=AUTHOR_SPACING)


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
        rows = r.candidate_rows(qs, since=since, limit=settings.EXPLORE_CANDIDATES)
        ordered = _rank(viewer, rows, gravity=gravity, personalize=personalize, default_reason=reason)
        return [(x["id"], x["reason"]) for x in ordered]

    return r.cached(r.cache_key("explore", viewer, kind, topic.slug if topic else ""), refresh, build)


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

    return r.cached(f"explore:hashtags:{limit}", False, build)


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
