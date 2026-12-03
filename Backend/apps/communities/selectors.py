"""Read rules for communities. Views and services both go through these helpers."""

from django.db.models import OuterRef, Q, Subquery
from rest_framework.exceptions import NotFound, PermissionDenied

from apps.social_graph.selectors import blocked_user_ids
from common.tags import filter_by_tag

from .models import Community, CommunityComment, CommunityPost, Membership

M = Membership


def membership_of(user, community):
    if not user or not user.is_authenticated:
        return None
    return Membership.objects.filter(community=community, user=user).first()


def is_active_member(user, community):
    m = membership_of(user, community)
    return bool(m and m.status == M.Status.ACTIVE)


def can_read(user, community, membership=None):
    """Public communities are readable by everyone; private ones by active members only."""
    if community.visibility == Community.Visibility.PUBLIC:
        return True
    membership = membership if membership is not None else membership_of(user, community)
    return bool(membership and membership.status == M.Status.ACTIVE)


def communities_for(viewer):
    """Every community the viewer may find, annotated with their own role and status."""
    mine = Membership.objects.filter(community=OuterRef("pk"), user=viewer)
    return (
        Community.objects.filter(is_suspended=False)
        .annotate(viewer_role=Subquery(mine.values("role")[:1]), viewer_status=Subquery(mine.values("status")[:1]))
        .select_related("created_by")
    )


def get_community(viewer, slug):
    community = communities_for(viewer).filter(slug=slug.lower()).first()
    if community is None:
        raise NotFound("Community not found.")
    return community


def readable_community(viewer, slug):
    community = get_community(viewer, slug)
    if not can_read(viewer, community, _annotated_membership(community)):
        raise PermissionDenied("Join this community to see its posts.")
    return community


def require_rank(viewer, community, min_role):
    """The viewer's active membership, if their role is at least `min_role`; else 403."""
    m = membership_of(viewer, community)
    if m is None or m.rank < M.RANK[min_role]:
        raise PermissionDenied("You don't have permission to do that in this community.")
    return m


def _annotated_membership(community):
    status = getattr(community, "viewer_status", None)
    if status is None:
        return None
    return Membership(role=community.viewer_role, status=status)


def posts_in(viewer, community, include_removed=False):
    qs = (
        CommunityPost.objects.filter(community=community, author__is_active=True)
        .exclude(author_id__in=blocked_user_ids(viewer))
        .select_related("author")
    )
    return qs if include_removed else qs.filter(removed_at__isnull=True)


def get_post(viewer, post_id, include_removed=False):
    """A community post the viewer can read (404 otherwise)."""
    post = (
        CommunityPost.objects.select_related("community", "author")
        .filter(pk=post_id, community__is_suspended=False, author__is_active=True)
        .exclude(author_id__in=blocked_user_ids(viewer))
        .first()
    )
    if post is None or not can_read(viewer, post.community):
        raise NotFound("Post not found.")
    if post.removed_at and not include_removed:
        raise NotFound("Post not found.")
    return post


def comments_on(viewer, post):
    return (
        CommunityComment.objects.filter(post=post, removed_at__isnull=True, author__is_active=True)
        .exclude(author_id__in=blocked_user_ids(viewer))
        .select_related("author")
    )


def get_comment(viewer, comment_id):
    comment = (
        CommunityComment.objects.select_related("post", "post__community", "author")
        .filter(pk=comment_id, removed_at__isnull=True, post__removed_at__isnull=True)
        .filter(post__community__is_suspended=False)
        .exclude(author_id__in=blocked_user_ids(viewer))
        .first()
    )
    if comment is None or not can_read(viewer, comment.post.community):
        raise NotFound("Comment not found.")
    return comment


def search(qs, q="", topic=""):
    if q:
        qs = qs.filter(Q(name__icontains=q) | Q(description__icontains=q) | Q(slug__icontains=q))
    if topic:
        qs = filter_by_tag(qs, "topics", topic)
    return qs
