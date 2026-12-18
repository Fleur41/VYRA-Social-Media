from datetime import timedelta

from celery import shared_task
from django.conf import settings
from django.utils import timezone

from .models import Post, PostMedia


@shared_task
def cleanup_orphan_media(max_age_hours=24):
    """Delete uploads that were never attached to a post."""
    cutoff = timezone.now() - timedelta(hours=max_age_hours)
    stale = PostMedia.objects.filter(post__isnull=True, created_at__lt=cutoff)
    count = 0
    for media in stale.iterator():
        media.delete()  # post_delete signal removes the file
        count += 1
    return count


@shared_task(bind=True, max_retries=3, default_retry_delay=30)
def process_video(self, media_id):
    """Inspect an uploaded video, store metadata + thumbnail, mark it ready or failed."""
    import logging

    from . import video

    logger = logging.getLogger(__name__)
    media = PostMedia.objects.filter(pk=media_id, media_type=PostMedia.MediaType.VIDEO).first()
    if media is None or media.processing_status != PostMedia.ProcessingStatus.PENDING:
        return None
    if not video.tools_available():
        # Infrastructure problem, not a bad file: retry rather than failing the upload.
        logger.error("video_processing_unavailable media=%s reason=ffmpeg_missing", media_id)
        raise self.retry()

    import tempfile

    try:
        with tempfile.TemporaryDirectory() as tmp:
            ext = "." + media.file.name.rsplit(".", 1)[-1]
            with video.local_copy(media.file, suffix=ext) as path:
                info = video.probe(path)
                _check_length(media, info.duration)
                main_side, extra_sides = video.rendition_sizes(info.width, info.height)
                main = video.transcode(path, f"{tmp}/main.mp4", main_side)
            out = video.probe(main)
            thumb = video.extract_thumbnail(main, at_seconds=min(1.0, out.duration / 2))
            extras = []
            for side in extra_sides:
                path = video.transcode(main, f"{tmp}/{side}.mp4", side)
                extras.append((f"{side}p", path, video.probe(path)))
            _check_length(media, info.duration)  # it may have become a reel meanwhile
            _store_processed(media, main, out, thumb, extras)
    except video.VideoProcessingError as exc:
        media.processing_status = PostMedia.ProcessingStatus.FAILED
        media.processing_error = str(exc)[:255]
        media.save(update_fields=["processing_status", "processing_error", "updated_at"])
        logger.info("video_processing_failed media=%s reason=%s", media_id, exc)
        return "failed"
    post = Post.objects.filter(media=media).first()
    if post is not None:
        from apps.tagging.services import announce

        announce(post)
    return "ready"


def _check_length(media, seconds):
    """A reel can be created before its video was measured, so its shorter limit is checked here too."""
    from .video import VideoProcessingError

    is_reel = Post.objects.filter(media=media, kind=Post.Kind.REEL).exists()
    max_seconds = settings.MAX_REEL_SECONDS if is_reel else settings.MAX_VIDEO_SECONDS
    if seconds > max_seconds:
        raise VideoProcessingError(f"Video is longer than {max_seconds} seconds.")


def _store_processed(media, main, info, thumb, extras):
    """Swap the upload for the clean MP4 (the original, metadata and all, is deleted) and save versions."""
    import io

    from django.core.files import File
    from django.core.files.base import ContentFile
    from django.db import transaction

    from apps.visual_search.hashing import dhash

    from .models import MediaRendition

    original = media.file.name
    with open(main, "rb") as fh:
        media.file.save("video.mp4", File(fh), save=False)
    media.duration_seconds = round(info.duration, 2)
    media.width, media.height, media.has_audio = info.width, info.height, info.has_audio
    media.thumbnail.save("thumb.jpg", ContentFile(thumb), save=False)
    media.phash = dhash(io.BytesIO(thumb))
    media.processing_status = PostMedia.ProcessingStatus.READY
    media.processing_error = ""
    with transaction.atomic():
        # Only what was measured here: the post, position and description may have been set meanwhile.
        media.save(
            update_fields=[
                "file",
                "duration_seconds",
                "width",
                "height",
                "has_audio",
                "thumbnail",
                "phash",
                "processing_status",
                "processing_error",
                "updated_at",
            ]
        )
        for old in media.renditions.all():  # a retried task starts clean
            old.delete()
        for label, path, rinfo in extras:
            rendition = MediaRendition(media=media, label=label, width=rinfo.width, height=rinfo.height)
            with open(path, "rb") as fh:
                rendition.file.save(f"{label}.mp4", File(fh), save=False)
            rendition.size = rendition.file.size
            rendition.save()
    if original and original != media.file.name:
        media.file.storage.delete(original)
