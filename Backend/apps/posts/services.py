import re

from django.db import transaction
from django.db.models import F
from django.utils import timezone
from rest_framework.exceptions import ValidationError

from apps.notifications.models import Notification
from apps.notifications.services import notify
from apps.visual_search.hashing import dhash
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


@transaction.atomic
def create_post(*, author, caption="", media_ids=(), **fields):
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
    return post


@transaction.atomic
def update_post(post, **fields):
    caption_changed = "caption" in fields and fields["caption"] != post.caption
    for key, value in fields.items():
        setattr(post, key, value)
    if caption_changed:
        post.edited_at = timezone.now()
    post.save()
    if caption_changed:
        _sync_hashtags(post)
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
    Post.objects.filter(pk=original.pk).update(repost_count=F("repost_count") + 1)
    notify(recipient=original.author, actor=user, verb=Notification.Verb.REPOST, post=original)
    return post
