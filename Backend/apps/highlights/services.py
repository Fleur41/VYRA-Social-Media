from django.db import transaction
from django.db.models import Max
from rest_framework.exceptions import ValidationError

from apps.stories.models import Story

from .models import Highlight, HighlightItem

MAX_HIGHLIGHTS = 100
MAX_STORIES_PER_HIGHLIGHT = 100


def _own_stories(owner, story_ids):
    """The owner's stories that still exist (active, or kept by a highlight/archive), in the given order."""
    story_ids = list(dict.fromkeys(story_ids))
    found = {s.pk: s for s in Story.objects.filter(author=owner, pk__in=story_ids)}
    if len(found) != len(story_ids):
        raise ValidationError({"story_ids": ["One or more stories are invalid or no longer available."]})
    return [found[i] for i in story_ids]


def _cover(owner, cover_story_id, stories):
    if cover_story_id is None:
        return stories[0] if stories else None
    if cover_story_id not in {s.pk for s in stories}:
        raise ValidationError({"cover_story_id": ["The cover must be one of the highlight's stories."]})
    return next(s for s in stories if s.pk == cover_story_id)


def _purge_orphans(story_ids):
    """Stories that just left their last highlight go now if they're expired and not archived."""
    from apps.stories.tasks import purgeable_stories

    for story in purgeable_stories().filter(pk__in=list(story_ids)):
        story.delete()  # signal removes the file


@transaction.atomic
def create_highlight(owner, *, title, story_ids, cover_story_id=None):
    if Highlight.objects.filter(owner=owner).count() >= MAX_HIGHLIGHTS:
        raise ValidationError({"detail": f"You can have up to {MAX_HIGHLIGHTS} highlights."})
    stories = _own_stories(owner, story_ids)
    position = (Highlight.objects.filter(owner=owner).aggregate(m=Max("position"))["m"] or 0) + 1
    highlight = Highlight.objects.create(
        owner=owner, title=title.strip(), cover=_cover(owner, cover_story_id, stories), position=position
    )
    HighlightItem.objects.bulk_create(
        HighlightItem(highlight=highlight, story=s, position=i) for i, s in enumerate(stories)
    )
    return highlight


@transaction.atomic
def update_highlight(highlight, *, title=None, story_ids=None, cover_story_id=None, position=None):
    """Rename, reorder or replace the stories (story_ids is the full new list), change the cover."""
    if title is not None:
        highlight.title = title.strip()
    if position is not None:
        highlight.position = position
    removed = set()
    if story_ids is not None:
        stories = _own_stories(highlight.owner, story_ids)
        if not stories:
            raise ValidationError({"story_ids": ["A highlight needs at least one story; delete it instead."]})
        current = set(highlight.items.values_list("story_id", flat=True))
        removed = current - {s.pk for s in stories}
        highlight.items.all().delete()
        HighlightItem.objects.bulk_create(
            HighlightItem(highlight=highlight, story=s, position=i) for i, s in enumerate(stories)
        )
    stories_now = list(Story.objects.filter(highlight_items__highlight=highlight).order_by("highlight_items__position"))
    if cover_story_id is not None:
        highlight.cover = _cover(highlight.owner, cover_story_id, stories_now)
    elif highlight.cover_id not in {s.pk for s in stories_now}:
        highlight.cover = stories_now[0] if stories_now else None
    highlight.save()
    _purge_orphans(removed)
    return highlight


@transaction.atomic
def add_stories(highlight, story_ids):
    stories = _own_stories(highlight.owner, story_ids)
    existing = set(highlight.items.values_list("story_id", flat=True))
    new = [s for s in stories if s.pk not in existing]
    if len(existing) + len(new) > MAX_STORIES_PER_HIGHLIGHT:
        raise ValidationError({"story_ids": [f"A highlight holds up to {MAX_STORIES_PER_HIGHLIGHT} stories."]})
    start = (highlight.items.aggregate(m=Max("position"))["m"] or 0) + 1
    HighlightItem.objects.bulk_create(
        HighlightItem(highlight=highlight, story=s, position=start + i) for i, s in enumerate(new)
    )
    if highlight.cover_id is None and stories:
        highlight.cover = stories[0]
        highlight.save(update_fields=["cover", "updated_at"])
    return highlight


@transaction.atomic
def remove_story(highlight, story_id):
    deleted, _ = HighlightItem.objects.filter(highlight=highlight, story_id=story_id).delete()
    if not deleted:
        raise ValidationError({"detail": "That story isn't in this highlight."})
    if highlight.cover_id == story_id:
        first = highlight.items.select_related("story").first()
        highlight.cover = first.story if first else None
        highlight.save(update_fields=["cover", "updated_at"])
    _purge_orphans([story_id])


@transaction.atomic
def delete_highlight(highlight):
    story_ids = list(highlight.items.values_list("story_id", flat=True))
    highlight.delete()
    _purge_orphans(story_ids)
