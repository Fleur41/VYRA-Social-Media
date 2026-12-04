from celery import shared_task
from django.utils import timezone

from .models import Story


def purgeable_stories():
    """
    Expired stories that aren't in a highlight, whose author doesn't keep a story archive and
    that aren't waiting on a moderator (a reported story is kept as evidence until it's decided).
    """
    from apps.moderation.models import Report

    waiting = [Report.Status.OPEN, Report.Status.REVIEWING]
    return (
        Story.objects.filter(expires_at__lte=timezone.now())
        .exclude(highlight_items__isnull=False)
        .exclude(author__settings__archive_stories=True)
        .exclude(reports__status__in=waiting)
    )


@shared_task
def purge_expired_stories():
    """Delete expired stories and their media (runs every 15 minutes via beat)."""
    count = 0
    for story in purgeable_stories().iterator():
        story.delete()  # signal removes the file
        count += 1
    return count


@shared_task(bind=True, max_retries=3, default_retry_delay=30)
def process_story_video(self, story_id):
    """Transcode a video story (drops its metadata) and make it visible to its audience."""
    import logging
    import tempfile

    from django.conf import settings
    from django.core.files import File

    from apps.posts import video

    logger = logging.getLogger(__name__)
    story = Story.objects.filter(pk=story_id, processing_status=Story.ProcessingStatus.PENDING).first()
    if story is None:
        return None
    if not video.tools_available():
        logger.error("video_processing_unavailable story=%s reason=ffmpeg_missing", story_id)
        raise self.retry()
    original = story.media.name
    try:
        with tempfile.TemporaryDirectory() as tmp:
            ext = "." + original.rsplit(".", 1)[-1]
            with video.local_copy(story.media, suffix=ext) as path:
                info = video.probe(path)
                if info.duration > settings.MAX_STORY_VIDEO_SECONDS:
                    raise video.VideoProcessingError(
                        f"Story videos can be at most {settings.MAX_STORY_VIDEO_SECONDS} seconds."
                    )
                main_side, _ = video.rendition_sizes(info.width, info.height)
                main = video.transcode(path, f"{tmp}/story.mp4", main_side)
            with open(main, "rb") as fh:
                story.media.save("story.mp4", File(fh), save=False)
    except video.VideoProcessingError as exc:
        Story.objects.filter(pk=story.pk).update(processing_status=Story.ProcessingStatus.FAILED)
        logger.info("story_video_failed story=%s reason=%s", story_id, exc)
        return "failed"
    story.processing_status = Story.ProcessingStatus.READY
    story.save(update_fields=["media", "processing_status", "updated_at"])
    if original != story.media.name:
        story.media.storage.delete(original)
    return "ready"
