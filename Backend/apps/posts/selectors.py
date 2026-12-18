"""
Single source of truth for "who can see which post". List and detail endpoints
both build on `visible_posts_for`, so the rules can't drift apart.
"""

from django.db.models import Exists, OuterRef, Q

from apps.social_graph.selectors import blocked_user_ids, close_friend_of_ids, following_ids, muted_ids

from .models import Post, PostMedia

# Everything PostSerializer reads, fetched once per page (mentions and tags live in apps/tagging).
POST_PREFETCH = (
    "media__renditions",
    "repost_of__media__renditions",
    "mentions__user",
    "tags__user",
)


def _visibility_q(viewer, prefix=""):
    p = prefix
    V = Post.Visibility
    q = Q(**{f"{p}visibility": V.PUBLIC, f"{p}author__is_private": False})
    if viewer and viewer.is_authenticated:
        q |= Q(**{f"{p}author": viewer})
        q |= Q(**{f"{p}visibility__in": [V.PUBLIC, V.FOLLOWERS], f"{p}author_id__in": following_ids(viewer)})
        q |= Q(**{f"{p}visibility": V.CLOSE_FRIENDS, f"{p}author_id__in": close_friend_of_ids(viewer)})
    return q


def visible_posts_for(viewer, *, processing=False):
    """
    All non-archived posts `viewer` is allowed to see (own archive and moderator-removed posts excluded).
    `processing` includes those they may see only once the video is ready.
    """
    blocked = blocked_user_ids(viewer)
    original_ok = Q(repost_of__isnull=True) | (
        _visibility_q(viewer, "repost_of__")
        & Q(repost_of__is_archived=False, repost_of__removed_at__isnull=True, repost_of__author__is_active=True)
        & ~Q(repost_of__author_id__in=blocked)
    )
    # Videos still processing (or failed) are only visible to their author.
    unprocessed = Exists(
        PostMedia.objects.filter(post=OuterRef("pk")).exclude(processing_status=PostMedia.ProcessingStatus.READY)
    )
    not_ready_for_viewer = Q(unprocessed)
    if viewer and viewer.is_authenticated:
        not_ready_for_viewer &= ~Q(author=viewer)
    posts = Post.objects.filter(is_archived=False, removed_at__isnull=True, author__is_active=True)
    if not processing:
        posts = posts.exclude(not_ready_for_viewer)
    return (
        posts.exclude(author_id__in=blocked)
        .filter(_visibility_q(viewer))
        .filter(original_ok)
        .select_related("author", "repost_of", "repost_of__author")
        .prefetch_related(*POST_PREFETCH)
    )


def feed_for(viewer):
    """
    Home feed: own posts + posts from accounts you follow, newest first.
    Muted accounts and posts you hid are excluded. Ranking beyond recency
    (relevance/diversity) is planned in the recommendations phase.
    """
    authors = list(following_ids(viewer)) + [viewer.pk]
    return (
        visible_posts_for(viewer)
        .filter(author_id__in=authors)
        .exclude(author_id__in=muted_ids(viewer))
        .exclude(hidden_by__user=viewer)
    )


def get_visible_post_or_none(viewer, post_id):
    return visible_posts_for(viewer).filter(pk=post_id).first()


def with_viewer_state(qs, viewer):
    """Annotate per-viewer flags in the same query (no N+1)."""
    from django.db.models import Exists, OuterRef, Q

    from apps.interactions.models import Bookmark, Like
    from apps.social_graph.models import Follow

    from .models import Post

    return qs.annotate(
        viewer_has_liked=Exists(Like.objects.filter(post=OuterRef("pk"), user=viewer)),
        viewer_has_saved=Exists(Bookmark.objects.filter(post=OuterRef("pk"), user=viewer)),
        # A repost in the feed counts as the original: reposting it reposts the original.
        viewer_has_reposted=Exists(
            Post.objects.filter(author=viewer).filter(
                Q(repost_of=OuterRef("pk")) | Q(repost_of=OuterRef("repost_of_id"))
            )
        ),
        viewer_follows_author=Exists(
            Follow.objects.filter(follower=viewer, following=OuterRef("author_id"), status=Follow.Status.ACCEPTED)
        ),
    )
