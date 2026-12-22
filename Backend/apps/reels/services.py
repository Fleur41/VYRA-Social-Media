import logging

from django.conf import settings
from django.core.files.base import ContentFile
from django.db import transaction
from django.db.models import F
from rest_framework.exceptions import ValidationError

from apps.posts.models import Post, PostMedia
from apps.posts.services import create_post
from common.idempotency import create_once

from .models import Audio, ReelAudio

logger = logging.getLogger(__name__)


def create_reel(*, author, client_id="", **fields):
    """With a `client_id`, asking again returns the reel made the first time."""
    return create_once(
        Post,
        author=author,
        client_id=client_id,
        create=lambda: _create_reel(author=author, client_id=client_id, **fields),
    )


@transaction.atomic
def _create_reel(*, author, media_id, caption="", audio_id=None, allow_audio_reuse=True, **fields):
    """
    A reel is a Post(kind=reel) with exactly one video. If `audio_id` is given the
    reel reuses that sound (with attribution); otherwise its own track becomes a
    new "original audio" once the video is processed.
    """
    media = PostMedia.objects.filter(pk=media_id, owner=author, post__isnull=True).first()
    if media is None or media.media_type != PostMedia.MediaType.VIDEO:
        raise ValidationError({"media_id": ["Upload one video for a reel."]})
    if media.duration_seconds and media.duration_seconds > settings.MAX_REEL_SECONDS:
        raise ValidationError({"media_id": [f"Reels can be at most {settings.MAX_REEL_SECONDS} seconds."]})

    audio = None
    if audio_id:
        audio = Audio.objects.filter(pk=audio_id, allow_reuse=True, creator__is_active=True).first()
        if audio is None:
            raise ValidationError({"audio_id": ["This sound isn't available."]})

    reel = create_post(author=author, caption=caption, media_ids=[media.pk], kind=Post.Kind.REEL, **fields)
    if audio:
        ReelAudio.objects.create(reel=reel, audio=audio)
        Audio.objects.filter(pk=audio.pk).update(use_count=F("use_count") + 1)
        from .tasks import apply_reused_audio

        transaction.on_commit(lambda: apply_reused_audio.delay(str(reel.pk)))
    else:
        from .tasks import create_original_audio

        transaction.on_commit(lambda: create_original_audio.delay(str(reel.pk), allow_reuse=allow_audio_reuse))
    return reel


def build_original_audio(reel, *, allow_reuse=True):
    """Extract the reel's soundtrack into an Audio. No-op if silent or not processed yet."""
    from apps.posts import video

    media = reel.media.first()
    if media is None or media.processing_status != PostMedia.ProcessingStatus.READY or not media.has_audio:
        return None
    if hasattr(reel, "reel_audio"):
        return reel.reel_audio.audio
    ext = "." + media.file.name.rsplit(".", 1)[-1]
    with video.local_copy(media.file, suffix=ext) as path:
        data = video.extract_audio(path)
    with transaction.atomic():
        audio = Audio(
            title=f"Original audio – {reel.author.username}",
            creator=reel.author,
            original_reel=reel,
            duration_seconds=media.duration_seconds,
            allow_reuse=allow_reuse,
            allow_download=reel.allow_downloads,
            use_count=1,
        )
        audio.file.save("audio.m4a", ContentFile(data), save=False)
        audio.save()
        ReelAudio.objects.create(reel=reel, audio=audio)
    return audio


def apply_reused_audio(reel):
    """
    Put the sound a reel reuses into its video (and the smaller versions), so it plays with that
    sound. Returns False if there's nothing to do: no sound linked, the sound has no file, or it's
    the reel's own original audio.
    """
    from django.core.files import File

    from apps.posts import video

    link = getattr(reel, "reel_audio", None)
    media = reel.media.first()
    if link is None or media is None or media.processing_status != PostMedia.ProcessingStatus.READY:
        return False
    audio = link.audio
    if not audio.file or audio.original_reel_id == reel.pk:
        return False
    duration = media.duration_seconds or 0
    if duration <= 0:
        return False
    import tempfile

    targets = [media, *media.renditions.all()]
    with tempfile.TemporaryDirectory() as tmp, video.local_copy(audio.file, suffix=".m4a") as sound:
        for i, target in enumerate(targets):
            old = target.file.name
            with video.local_copy(target.file, suffix=".mp4") as path:
                out = video.replace_audio(path, sound, f"{tmp}/{i}.mp4", duration)
            with open(out, "rb") as fh:
                target.file.save("video.mp4", File(fh), save=False)
            if target is media:
                media.has_audio = True
                media.save(update_fields=["file", "has_audio", "updated_at"])
            else:
                target.size = target.file.size
                target.save(update_fields=["file", "size"])
            if old and old != target.file.name:
                target.file.storage.delete(old)
    return True
