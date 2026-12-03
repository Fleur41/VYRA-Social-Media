"""
Search queries. Every query starts from the same visibility rules the rest of the API
uses (blocked, private, removed, suspended and archived content never appears).

On PostgreSQL, matching is typo-tolerant through pg_trgm word similarity, backed by
GIN trigram indexes (migration 0002). Other databases (SQLite in tests) fall back to
plain substring matching, ordered by recency.
"""

from django.db import connection
from django.db.models import Case, Count, Exists, IntegerField, OuterRef, Q, Value, When
from django.db.models.functions import Greatest

from apps.posts.models import Hashtag, Post
from apps.posts.selectors import visible_posts_for, with_viewer_state
from apps.social_graph.selectors import blocked_user_ids, following_ids, muted_ids

MIN_QUERY, MAX_QUERY = 2, 100


def clean_query(raw):
    q = " ".join((raw or "").split())[:MAX_QUERY]
    return q if len(q.lstrip("#@")) >= MIN_QUERY else ""


def _trigram():
    """Trigram matching needs PostgreSQL and at least 3 characters to be meaningful."""
    return connection.vendor == "postgresql"


def _word_similarity(q, field):
    from django.contrib.postgres.search import TrigramWordSimilarity

    return TrigramWordSimilarity(q, field)


def public_post_filter(prefix=""):
    """Posts anyone may see: what hashtag counts and trending are allowed to count."""
    p = prefix
    return Q(
        **{
            f"{p}visibility": Post.Visibility.PUBLIC,
            f"{p}author__is_private": False,
            f"{p}author__is_active": True,
            f"{p}is_archived": False,
            f"{p}removed_at__isnull": True,
        }
    )


# --- people -----------------------------------------------------------------------
def search_users(viewer, raw):
    from apps.accounts.models import User

    q = clean_query(raw).lstrip("@")
    if not q:
        return User.objects.none()
    qs = User.objects.filter(is_active=True).exclude(pk__in=blocked_user_ids(viewer))
    exact = Case(When(username__iexact=q, then=Value(1)), default=Value(0), output_field=IntegerField())
    followed = Exists(following_ids(viewer).filter(following_id=OuterRef("pk")))
    if _trigram() and len(q) >= 3:
        sim = Greatest(_word_similarity(q, "username"), _word_similarity(q, "display_name"))
        return (
            qs.filter(
                Q(username__trigram_word_similar=q)
                | Q(display_name__trigram_word_similar=q)
                | Q(username__istartswith=q)
            )
            .annotate(exact=exact, sim=sim, followed=followed)
            .order_by("-exact", "-followed", "-sim", "username")
        )
    prefix = Case(When(username__istartswith=q, then=Value(1)), default=Value(0), output_field=IntegerField())
    return (
        qs.filter(Q(username__icontains=q) | Q(display_name__icontains=q))
        .annotate(exact=exact, prefix=prefix, followed=followed)
        .order_by("-exact", "-followed", "-prefix", "username")
    )


# --- hashtags ---------------------------------------------------------------------
def hashtags_with_counts(qs):
    """Annotate public post counts. Tags only used on private posts have 0 and are dropped."""
    return qs.annotate(post_count=Count("posts", filter=public_post_filter("posts__"), distinct=True)).filter(
        post_count__gt=0
    )


def search_hashtags(viewer, raw):
    q = clean_query(raw).lstrip("#").lower()
    if not q:
        return Hashtag.objects.none()
    exact = Case(When(name=q, then=Value(1)), default=Value(0), output_field=IntegerField())
    if _trigram() and len(q) >= 3:
        qs = Hashtag.objects.filter(Q(name__trigram_word_similar=q) | Q(name__startswith=q)).annotate(
            sim=_word_similarity(q, "name")
        )
        return hashtags_with_counts(qs).annotate(exact=exact).order_by("-exact", "-sim", "-post_count", "name")
    qs = Hashtag.objects.filter(name__contains=q)
    return hashtags_with_counts(qs).annotate(exact=exact).order_by("-exact", "-post_count", "name")


# --- communities ------------------------------------------------------------------
def search_communities(viewer, raw):
    from apps.communities.models import Membership
    from apps.communities.selectors import communities_for

    q = clean_query(raw).lstrip("#")
    if not q:
        return communities_for(viewer).none()
    qs = communities_for(viewer).exclude(
        pk__in=Membership.objects.filter(user=viewer, status=Membership.Status.BANNED).values("community_id")
    )
    if _trigram() and len(q) >= 3:
        return (
            qs.filter(Q(name__trigram_word_similar=q) | Q(slug__istartswith=q))
            .annotate(sim=_word_similarity(q, "name"))
            .order_by("-sim", "-member_count", "slug")
        )
    return qs.filter(Q(name__icontains=q) | Q(slug__icontains=q)).order_by("-member_count", "slug")


# --- posts ------------------------------------------------------------------------
def searchable_posts(viewer):
    """Posts the viewer can see, minus muted accounts and posts they hid."""
    return (
        visible_posts_for(viewer)
        .exclude(author_id__in=muted_ids(viewer))
        .exclude(hidden_by__user=viewer)
        .filter(repost_of__isnull=True)
    )


def search_posts(viewer, raw):
    q = clean_query(raw)
    if not q:
        return Post.objects.none()
    tag = q.lstrip("#").lower()
    has_tag = Exists(Post.hashtags.through.objects.filter(post_id=OuterRef("pk"), hashtag__name=tag))
    qs = searchable_posts(viewer)
    if q.startswith("#"):
        qs = qs.filter(has_tag)  # an explicit hashtag search means exactly that tag
        return with_viewer_state(qs.order_by("-like_count", "-created_at"), viewer)
    if _trigram() and len(q) >= 3:
        qs = qs.filter(Q(caption__trigram_word_similar=q) | has_tag).annotate(sim=_word_similarity(q, "caption"))
        return with_viewer_state(qs.order_by("-sim", "-created_at"), viewer)
    qs = qs.filter(Q(caption__icontains=q) | has_tag)
    return with_viewer_state(qs.order_by("-created_at"), viewer)
