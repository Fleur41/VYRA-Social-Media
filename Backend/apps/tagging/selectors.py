from django.db.models import Case, Exists, IntegerField, OuterRef, Q, Value, When

from apps.accounts.models import User, UserSettings
from apps.posts.selectors import visible_posts_for
from apps.social_graph.models import Follow
from apps.social_graph.selectors import blocked_user_ids, following_ids

from .models import PostTag

Audience = UserSettings.Audience
SUGGEST_LIMIT = 10


def mentionable_users(viewer, q, field="allow_mentions_from"):
    """
    Autocomplete for '@' and 'Tag people': username/display-name prefix, only accounts that
    accept mentions (or tags) from the viewer. People you follow come first.
    """
    q = (q or "").strip().lstrip("@").lower()
    if not q:
        return User.objects.none()
    follows_viewer_back = Exists(
        Follow.objects.filter(follower=OuterRef("pk"), following=viewer, status=Follow.Status.ACCEPTED)
    )
    setting = f"settings__{field}"
    followed = Case(When(pk__in=following_ids(viewer), then=Value(1)), default=Value(0), output_field=IntegerField())
    return (
        User.objects.filter(is_active=True)
        .filter(Q(username__startswith=q) | Q(display_name__istartswith=q))
        .exclude(pk=viewer.pk)
        .exclude(pk__in=blocked_user_ids(viewer))
        .annotate(follows_back=follows_viewer_back, followed=followed)
        .filter(
            Q(**{setting: Audience.EVERYONE})
            | Q(**{setting: Audience.FOLLOWING, "follows_back": True})
            | Q(settings__isnull=True)
        )
        .order_by("-followed", "username")[:SUGGEST_LIMIT]
    )


def tagged_posts(viewer, owner):
    """Posts `owner` is tagged in (approved) that the viewer may see: the profile's Tagged tab."""
    return visible_posts_for(viewer).filter(
        Exists(PostTag.objects.filter(post=OuterRef("pk"), user=owner, status=PostTag.Status.APPROVED))
    )


def pending_tags_for(user):
    visible = visible_posts_for(user).values("pk")
    return (
        PostTag.objects.filter(user=user, status=PostTag.Status.PENDING, post_id__in=visible)
        .select_related("user", "tagged_by")
        .order_by("-created_at")
    )
