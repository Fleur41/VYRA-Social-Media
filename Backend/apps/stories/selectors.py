"""
Who can see which story. Every query filters on `expires_at > now`, so expired
stories are never served, whatever the client has cached.
"""

from django.db.models import Exists, OuterRef, Q, Subquery
from django.utils import timezone

from apps.social_graph.selectors import (
    blocked_user_ids,
    close_friend_of_ids,
    following_ids,
    muted_ids,
    story_hidden_from_ids,
)

from .models import Story, StoryReaction, StoryView


def active_stories():
    return Story.objects.filter(expires_at__gt=timezone.now(), author__is_active=True, removed_at__isnull=True)


def visible_stories_for(viewer):
    A = Story.Audience
    following = following_ids(viewer)
    visible = (
        Q(author=viewer)
        | Q(audience=A.FOLLOWERS, author__is_private=False)
        | Q(audience=A.FOLLOWERS, author_id__in=following)
        | Q(audience=A.CLOSE_FRIENDS, author_id__in=close_friend_of_ids(viewer))
    )
    return (
        active_stories()
        .exclude(author_id__in=blocked_user_ids(viewer))
        .exclude(author_id__in=story_hidden_from_ids(viewer))
        .filter(visible)
        .filter(Q(processing_status=Story.ProcessingStatus.READY) | Q(author=viewer))
        .annotate(
            viewer_has_seen=Exists(StoryView.objects.filter(story=OuterRef("pk"), viewer=viewer)),
            viewer_reaction=Subquery(
                StoryReaction.objects.filter(story=OuterRef("pk"), user=viewer).values("emoji")[:1]
            ),
        )
        .select_related("author")
    )


def tray_authors_for(viewer):
    """Authors with active stories for the top-of-home tray: me + accounts I follow (not muted)."""
    authors = set(following_ids(viewer)) - set(muted_ids(viewer))
    authors.add(viewer.pk)
    return visible_stories_for(viewer).filter(author_id__in=authors)
