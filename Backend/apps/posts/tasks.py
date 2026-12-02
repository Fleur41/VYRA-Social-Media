from datetime import timedelta

from celery import shared_task
from django.conf import settings
from django.utils import timezone

from .models import PostMedia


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
    import io
    import logging

    from django.core.files.base import ContentFile

    from apps.visual_search.hashing import dhash

    from . import video

    logger = logging.getLogger(__name__)
    media = PostMedia.objects.filter(pk=media_id, media_type=PostMedia.MediaType.VIDEO).first()
    if media is None or media.processing_status != PostMedia.ProcessingStatus.PENDING:
        return None
    if not video.tools_available():
        # Infrastructure problem, not a bad file: retry rather than failing the upload.
        logger.error("video_processing_unavailable media=%s reason=ffmpeg_missing", media_id)
        raise self.retry()

    try:
        ext = "." + media.file.name.rsplit(".", 1)[-1]
        with video.local_copy(media.file, suffix=ext) as path:
            info = video.probe(path)
            max_seconds = settings.MAX_VIDEO_SECONDS
            if info.duration > max_seconds:
                raise video.VideoProcessingError(f"Video is longer than {max_seconds} seconds.")
            thumb = video.extract_thumbnail(path, at_seconds=min(1.0, info.duration / 2))
    except video.VideoProcessingError as exc:
        media.processing_status = PostMedia.ProcessingStatus.FAILED
        media.processing_error = str(exc)[:255]
        media.save(update_fields=["processing_status", "processing_error", "updated_at"])
        logger.info("video_processing_failed media=%s reason=%s", media_id, exc)
        return "failed"

    media.duration_seconds = round(info.duration, 2)
    media.width, media.height, media.has_audio = info.width, info.height, info.has_audio
    media.thumbnail.save("thumb.jpg", ContentFile(thumb), save=False)
    media.phash = dhash(io.BytesIO(thumb))
    media.processing_status = PostMedia.ProcessingStatus.READY
    media.processing_error = ""
    media.save()
    return "ready"
