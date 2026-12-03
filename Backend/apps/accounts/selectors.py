from django.contrib.auth import get_user_model
from django.db.models import Count, OuterRef, Q, Subquery, Value
from django.db.models.functions import Coalesce

User = get_user_model()


def _count_subquery(model_qs, outer_field):
    return Coalesce(
        Subquery(
            model_qs.filter(**{outer_field: OuterRef("pk")})
            .order_by()
            .values(outer_field)
            .annotate(c=Count("pk"))
            .values("c")[:1]
        ),
        Value(0),
    )


def with_profile_counts(qs):
    """Annotate posts/followers/following counts without join fan-out."""
    from apps.posts.models import Post
    from apps.social_graph.models import Follow

    accepted = Follow.objects.filter(status=Follow.Status.ACCEPTED)
    return qs.annotate(
        posts_count=_count_subquery(Post.objects.filter(is_archived=False, removed_at__isnull=True), "author"),
        followers_count=_count_subquery(accepted, "following"),
        following_count=_count_subquery(accepted, "follower"),
    )


def search_users(viewer, query):
    from apps.social_graph.selectors import blocked_user_ids

    qs = User.objects.filter(is_active=True).exclude(pk__in=blocked_user_ids(viewer))
    query = (query or "").strip().lstrip("@")
    if query:
        qs = qs.filter(Q(username__icontains=query) | Q(display_name__icontains=query))
    return qs
