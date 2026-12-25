import re

from django.db import transaction
from django.db.models import F
from django.utils import timezone
from rest_framework.exceptions import ValidationError

from apps.notifications.models import Notification
from apps.notifications.services import notify
from apps.visual_search.hashing import dhash
from common.idempotency import create_once
from common.validators import strip_image_metadata, validate_image_file, validate_video_file

from .models import Hashtag, Post, PostMedia

HASHTAG_RE = re.compile(r"(?<!\w)#(\w{1,100})", re.UNICODE)
MAX_HASHTAGS = 30


def extract_hashtags(text):
    seen = []
    for tag in HASHTAG_RE.findall(text or ""):
        tag = tag.lower()
        if tag not in seen:
            seen.append(tag)
    return seen[:MAX_HASHTAGS]


def _sync_hashtags(post):
    names = extract_hashtags(post.caption)
    tags = []
    for name in names:
        tag, _ = Hashtag.objects.get_or_create(name=name)
        tags.append(tag)
    post.hashtags.set(tags)


def upload_media(*, owner, file, alt_text=""):
    content_type = getattr(file, "content_type", "") or ""
    from django.core.exceptions import ValidationError as DjangoValidationError

    try:
        if content_type.startswith("video/"):
            validate_video_file(file)
            media = PostMedia.objects.create(
                owner=owner,
                file=file,
                media_type=PostMedia.MediaType.VIDEO,
                alt_text=alt_text,
                processing_status=PostMedia.ProcessingStatus.PENDING,
            )
            from .tasks import process_video

            # Queue only after the row is committed so the worker can see it.
            transaction.on_commit(lambda: process_video.delay(str(media.pk)))
            return media
        validate_image_file(file)
        clean, width, height = strip_image_metadata(file)
        fingerprint = dhash(clean)
    except DjangoValidationError as exc:
        raise ValidationError({"file": exc.messages}) from exc
    return PostMedia.objects.create(
        owner=owner,
        file=clean,
        media_type=PostMedia.MediaType.IMAGE,
        alt_text=alt_text,
        width=width,
        height=height,
        phash=fingerprint,
    )


def _sync_people(post, tags=None):
    """@mentions in the caption, and (when given) the people tagged. Lives in apps/tagging."""
    from apps.tagging.services import set_tags, sync_mentions

    sync_mentions(author=post.author, text=post.caption, post=post)
    if tags is not None:
        set_tags(post, post.author, tags)


def create_post(*, author, client_id="", **fields):
    """With a `client_id`, asking again returns the post made the first time."""
    return create_once(
        Post,
        author=author,
        client_id=client_id,
        create=lambda: _create_post(author=author, client_id=client_id, **fields),
    )


@transaction.atomic
def _create_post(*, author, caption="", media_ids=(), tags=None, **fields):
    from apps.antispam.checks import screen

    screen(author, caption, "post")
    media_ids = list(dict.fromkeys(media_ids))  # de-duplicate, keep order
    media = list(PostMedia.objects.select_for_update().filter(id__in=media_ids, owner=author, post__isnull=True))
    if len(media) != len(media_ids):
        raise ValidationError({"media_ids": ["One or more media items are invalid or already used."]})
    if not media and not caption.strip():
        raise ValidationError({"detail": "A post needs a caption or at least one media item."})
    post = Post.objects.create(author=author, caption=caption, **fields)
    order = {mid: i for i, mid in enumerate(media_ids)}
    for m in media:
        m.post = post
        m.position = order[m.id]
        m.save(update_fields=["post", "position", "updated_at"])
    _sync_hashtags(post)
    _sync_people(post, tags)
    return post


def _set_media(post, media_ids):
    """Makes `media_ids` the post's media, in that order. What's left out is deleted. True if anything changed."""
    media_ids = list(dict.fromkeys(media_ids))
    Post.objects.select_for_update().get(pk=post.pk)  # two edits at once take turns
    current = {m.pk: m for m in PostMedia.objects.filter(post=post)}
    if media_ids == list(current):
        return False
    if post.kind == Post.Kind.REEL or post.repost_of_id:
        raise ValidationError({"media_ids": ["Only the photos and videos of a post can be changed."]})
    new_ids = [i for i in media_ids if i not in current]
    new = {
        m.pk: m
        for m in PostMedia.objects.select_for_update().filter(pk__in=new_ids, owner=post.author, post__isnull=True)
    }
    if len(new) != len(new_ids):
        raise ValidationError({"media_ids": ["One or more media items are invalid or already used."]})
    if any(m.processing_status != PostMedia.ProcessingStatus.READY for m in new.values()):
        # It would hide a post people can already see.
        raise ValidationError({"media_ids": ["Wait until the new video is ready."]})
    dropped = [m for pk, m in current.items() if pk not in media_ids]
    if dropped:
        from apps.tagging.services import drop_tags_on

        drop_tags_on(post, dropped)
        for m in dropped:
            m.delete()  # the post_delete signal removes its files
    for position, pk in enumerate(media_ids):
        m = current.get(pk) or new[pk]
        if (m.post_id, m.position) != (post.pk, position):
            m.post, m.position = post, position
            m.save(update_fields=["post", "position", "updated_at"])
    getattr(post, "_prefetched_objects_cache", {}).pop("media", None)
    return True


@transaction.atomic
def update_post(post, *, tags=None, media_ids=None, **fields):
    media_changed = media_ids is not None and _set_media(post, media_ids)
    caption_changed = "caption" in fields and fields["caption"] != post.caption
    if caption_changed or media_changed:
        caption = fields.get("caption", post.caption)
        if not caption.strip() and not post.repost_of_id and not post.media.exists():
            field = "caption" if caption_changed else "media_ids"
            raise ValidationError({field: ["A post needs a caption or at least one media item."]})
    if caption_changed:
        from apps.antispam.checks import screen

        screen(post.author, fields["caption"], "post")
    audience_changed = "visibility" in fields and fields["visibility"] != post.visibility
    for key, value in fields.items():
        setattr(post, key, value)
    if caption_changed or media_changed:
        post.edited_at = timezone.now()
    post.save()
    if caption_changed:
        _sync_hashtags(post)
    if caption_changed or audience_changed or tags is not None:
        # A narrower audience drops mentions of people who can no longer see the post.
        _sync_people(post, tags)
    return post


@transaction.atomic
def delete_post(post):
    original_id = post.repost_of_id
    post.delete()  # media rows cascade; the post_delete signal removes files
    if original_id:
        Post.objects.filter(pk=original_id, repost_count__gt=0).update(repost_count=F("repost_count") - 1)


@transaction.atomic
def repost(*, user, original, caption=""):
    """Repost with attribution. Only public posts from public accounts can be reposted."""
    if original.repost_of_id:
        original = original.repost_of  # always attribute the original creator
    if original.author_id == user.pk:
        raise ValidationError({"detail": "You can't repost your own post."})
    if original.visibility != Post.Visibility.PUBLIC or original.author.is_private:
        raise ValidationError({"detail": "This post can't be reposted."})
    if Post.objects.filter(author=user, repost_of=original).exists():
        raise ValidationError({"detail": "You already reposted this."})
    post = Post.objects.create(author=user, caption=caption, repost_of=original)
    _sync_hashtags(post)
    _sync_people(post)
    Post.objects.filter(pk=original.pk).update(repost_count=F("repost_count") + 1)
    notify(recipient=original.author, actor=user, verb=Notification.Verb.REPOST, post=original)
    return post


def undo_repost(*, user, post):
    """Removes this person's repost of the post (or of the original, for a repost). The new count."""
    original = post.repost_of or post
    mine = Post.objects.filter(author=user, repost_of=original).first()
    if mine is not None:
        delete_post(mine)
    return Post.objects.get(pk=original.pk).repost_count
