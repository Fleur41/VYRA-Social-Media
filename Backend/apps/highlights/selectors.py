from django.db.models import Prefetch

from apps.social_graph.selectors import is_close_friend
from apps.stories.models import Story

from .models import Highlight, HighlightItem


def can_see_close_friends(viewer, owner):
    return viewer.pk == owner.pk or is_close_friend(owner, viewer)


def visible_items(items, *, close_friends_ok, hidden=False):
    """
    Close-friends stories in a highlight are shown only to the owner's current close friends.
    Someone the owner hid their story from sees no highlight items; removed stories are never shown.
    """
    if hidden:
        return []
    return [
        i
        for i in items
        if i.story.removed_at is None
        and i.story.processing_status == Story.ProcessingStatus.READY
        and (close_friends_ok or i.story.audience != Story.Audience.CLOSE_FRIENDS)
    ]


def highlights_of(owner):
    """Callers check profile access first (can_view_profile_content)."""
    items = HighlightItem.objects.select_related("story", "story__author").order_by("position", "added_at")
    return (
        Highlight.objects.filter(owner=owner)
        .select_related("cover", "owner")
        .prefetch_related(Prefetch("items", queryset=items))
    )


def archived_stories(owner):
    """Your stories that are past 24 hours but kept (in a highlight or by the archive), newest first."""
    from django.utils import timezone

    return Story.objects.filter(author=owner, expires_at__lte=timezone.now()).select_related("author")
