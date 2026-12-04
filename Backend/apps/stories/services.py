from django.core.exceptions import ValidationError as DjangoValidationError
from django.db import IntegrityError, transaction
from django.db.models import F
from rest_framework.exceptions import PermissionDenied, ValidationError

from common.validators import strip_image_metadata, validate_image_file, validate_video_file

from .models import Story, StoryReaction, StoryView

ALLOWED_REACTIONS = {
    "❤️",
    "😂",
    "😮",
    "😢",
    "🔥",
    "👏",
    "🙏",
    "😍",
    "🎉",
    "💯",
    "🥹",
    "😎",
    "🤩",
    "💪",
    "👀",
    "😭",
    "🥰",
    "😅",
    "🤯",
    "🙌",
    "✨",
    "🫶",
    "🤣",
    "😱",
}


def create_story(*, author, file, caption="", alt_text="", audience=Story.Audience.FOLLOWERS, allow_reactions=True):
    content_type = getattr(file, "content_type", "") or ""
    try:
        if content_type.startswith("video/"):
            validate_video_file(file)
            media_type, stored = Story.MediaType.VIDEO, file
        else:
            validate_image_file(file)
            stored, _, _ = strip_image_metadata(file)
            media_type = Story.MediaType.IMAGE
    except DjangoValidationError as exc:
        raise ValidationError({"file": exc.messages}) from exc
    return Story.objects.create(
        author=author,
        media=stored,
        media_type=media_type,
        caption=caption,
        alt_text=alt_text,
        audience=audience,
        allow_reactions=allow_reactions,
    )


def mark_viewed(story, viewer):
    """Record a view once per viewer. The author's own views aren't counted."""
    if story.author_id == viewer.pk:
        return
    try:
        with transaction.atomic():
            StoryView.objects.create(story=story, viewer=viewer)
    except IntegrityError:
        return
    Story.objects.filter(pk=story.pk).update(view_count=F("view_count") + 1)


def react(story, user, emoji):
    if story.author_id == user.pk:
        raise ValidationError({"detail": "You can't react to your own story."})
    if not story.allow_reactions:
        raise PermissionDenied("Reactions are turned off for this story.")
    if emoji not in ALLOWED_REACTIONS:
        raise ValidationError({"emoji": ["Unsupported reaction."]})
    reaction, created = StoryReaction.objects.update_or_create(story=story, user=user, defaults={"emoji": emoji})
    if created:  # changing your emoji doesn't notify again
        from apps.notifications.models import Notification
        from apps.notifications.services import notify

        notify(recipient=story.author, actor=user, verb=Notification.Verb.STORY_REACTION, story=story)
    return reaction


def delete_story(story):
    story.delete()  # post_delete signal removes the file
