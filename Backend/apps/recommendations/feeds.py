"""
Ranked Home and Reels (ADR-034). Both return [(post_id, reason)] for RankedPagination;
each page re-checks visibility so blocks, mutes and hides apply at once.

Home  = you + people you follow (the same set as the Latest feed), ordered by
        recency x log(engagement) x affinity x interests, creators spaced out.
Reels = reels you may see, popular-with-decay, people you follow and interests boosted.
"""

from datetime import timedelta

from django.conf import settings
from django.utils import timezone

from apps.posts.selectors import feed_for
from apps.social_graph.selectors import following_ids

from . import ranking as r

HOME_GRAVITY = 1.1
SEEN_FACTOR_HOME, SEEN_FACTOR_REELS = 0.4, 0.15
OWN_RECENT_HOURS, OWN_BOOST = 2, 3.0
REELS_GRAVITY = 1.5
REELS_FOLLOWED_BOOST = 1.5
INTEREST_BOOST = 1.6


def _home(viewer):
    now = timezone.now()
    rows = r.candidate_rows(feed_for(viewer), limit=settings.HOME_CANDIDATES, popular_too=False)
    activity = r.author_activity(viewer)
    wanted = r.interests(viewer)
    already = r.seen(viewer, rows)
    for row in rows:
        score = r.quality(row) / (r.age_hours(row, now) + 2) ** HOME_GRAVITY
        if row["id"] in already:
            score *= SEEN_FACTOR_HOME
        reason = "From an account you follow"
        if row["author_id"] == viewer.pk:
            reason = "Your post"
            if r.age_hours(row, now) < OWN_RECENT_HOURS:
                score *= OWN_BOOST
        else:
            score *= r.affinity(activity, row["author_id"])
            tag = r.matched_interest(row, wanted)
            if tag:
                score *= INTEREST_BOOST
                reason = f"Because you're interested in #{tag}"
            if activity.get(row["author_id"], {}).get("interactions", 0) >= r.STRONG_AFFINITY:
                reason = f"You often interact with @{row['author__username']}"
        row["score"], row["reason"] = score, reason
    return [(x["id"], x["reason"]) for x in r.diversify(r.by_score(rows), spacing=settings.HOME_AUTHOR_SPACING)]


def _reels(viewer):
    from apps.reels.selectors import reels_feed_for

    now = timezone.now()
    since = now - timedelta(days=settings.REELS_WINDOW_DAYS)
    qs = reels_feed_for(viewer).exclude(author=viewer)
    rows = r.candidate_rows(qs, limit=settings.EXPLORE_CANDIDATES, since=since)
    activity = r.author_activity(viewer)
    wanted = r.interests(viewer)
    followed = set(following_ids(viewer))
    already = r.seen(viewer, rows)
    for row in rows:
        score = r.hot_score(row, now, REELS_GRAVITY) * r.affinity(activity, row["author_id"])
        if row["id"] in already:
            score *= SEEN_FACTOR_REELS
        reason = "Suggested for you"
        tag = r.matched_interest(row, wanted)
        if tag:
            score *= INTEREST_BOOST
            reason = f"Because you're interested in #{tag}"
        if row["author_id"] in followed:
            score *= REELS_FOLLOWED_BOOST
            reason = "From an account you follow"
        row["score"], row["reason"] = score, reason
    return [(x["id"], x["reason"]) for x in r.diversify(r.by_score(rows), spacing=4)]


def ranked_home(viewer, refresh=False):
    return r.cached(r.cache_key("home", viewer), refresh, lambda: _home(viewer))


def ranked_reels(viewer, refresh=False):
    return r.cached(r.cache_key("reels", viewer), refresh, lambda: _reels(viewer))


def page_posts(viewer, page, *, reels=False):
    """Load one page of ranked ids, keeping order and dropping anything no longer visible."""
    from apps.posts.selectors import with_viewer_state
    from apps.reels.selectors import reels_feed_for

    ids = [pk for pk, _ in page]
    qs = (reels_feed_for(viewer) if reels else feed_for(viewer)).filter(pk__in=ids)
    found = {p.pk: p for p in with_viewer_state(qs, viewer)}
    return [found[pk] for pk in ids if pk in found]
