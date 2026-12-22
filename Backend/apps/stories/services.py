from django.core.exceptions import ValidationError as DjangoValidationError
from django.db import IntegrityError, transaction
from django.db.models import F
from rest_framework.exceptions import PermissionDenied, ValidationError

from common.idempotency import create_once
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


def create_story(*, author, client_id="", **fields):
    """With a `client_id`, asking again returns the story made the first time."""
    return create_once(
        Story,
        author=author,
        client_id=client_id,
        create=lambda: _create_story(author=author, client_id=client_id, **fields),
    )


def _create_story(
    *,
    author,
    file,
    client_id="",
    caption="",
    alt_text="",
    audience=Story.Audience.FOLLOWERS,
    allow_reactions=True,
    allow_replies=True,
):
    content_type = getattr(file, "content_type", "") or ""
    try:
        if content_type.startswith("video/"):
            validate_video_file(file)  # transcoded (and its metadata dropped) by the worker before others see it
            media_type, stored = Story.MediaType.VIDEO, file
        else:
            validate_image_file(file)
            stored, _, _ = strip_image_metadata(file)
            media_type = Story.MediaType.IMAGE
    except DjangoValidationError as exc:
        raise ValidationError({"file": exc.messages}) from exc
    story = Story.objects.create(
        author=author,
        media=stored,
        media_type=media_type,
        caption=caption,
        alt_text=alt_text,
        audience=audience,
        allow_reactions=allow_reactions,
        allow_replies=allow_replies,
        client_id=client_id,
        processing_status=Story.ProcessingStatus.PENDING
        if media_type == Story.MediaType.VIDEO
        else Story.ProcessingStatus.READY,
    )
    if media_type == Story.MediaType.VIDEO:
        from .tasks import process_story_video

        sid = str(story.pk)
        transaction.on_commit(lambda: process_story_video.delay(sid))
    return story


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


def unreact(story, user):
    from apps.notifications.models import Notification
    from apps.notifications.services import withdraw

    StoryReaction.objects.filter(story=story, user=user).delete()
    withdraw(verbs=[Notification.Verb.STORY_REACTION], actor=user, story=story)


@transaction.atomic
def reply(story, user, body, client_id=""):
    """
    A reply goes to the author as a direct message that shows which story it answers, under the
    usual messaging rules (a request if they don't follow you; refused if they don't take requests).
    """
    from apps.messaging.models import Membership
    from apps.messaging.services import send_message, start_direct

    if story.author_id == user.pk:
        raise ValidationError({"detail": "You can't reply to your own story."})
    if not story.allow_replies:
        raise PermissionDenied("Replies are turned off for this story.")
    conversation = start_direct(user, story.author)
    membership = Membership.objects.get(conversation=conversation, user=user)
    message, _ = send_message(membership=membership, body=body, story=story, client_id=client_id)
    return message


def delete_story(story):
    story.delete()  # post_delete signal removes the file
