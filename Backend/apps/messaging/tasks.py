import logging
import tempfile

from celery import shared_task
from django.core.files import File

from .models import Attachment

logger = logging.getLogger(__name__)


@shared_task(bind=True, max_retries=3, default_retry_delay=30)
def process_attachment_video(self, attachment_id):
    """
    Transcode a video attachment to MP4 without metadata, then let the chat open it. The original
    upload (which may carry the phone's location) is deleted.
    """
    from apps.posts import video

    attachment = Attachment.objects.filter(pk=attachment_id, processing_status="pending").first()
    if attachment is None:
        return None
    if not video.tools_available():
        logger.error("video_processing_unavailable attachment=%s reason=ffmpeg_missing", attachment_id)
        raise self.retry()
    original = attachment.file.name
    try:
        with tempfile.TemporaryDirectory() as tmp:
            ext = "." + original.rsplit(".", 1)[-1]
            with video.local_copy(attachment.file, suffix=ext) as path:
                info = video.probe(path)
                main_side, _ = video.rendition_sizes(info.width, info.height)
                main = video.transcode(path, f"{tmp}/video.mp4", main_side)
            out = video.probe(main)
            with open(main, "rb") as fh:
                attachment.file.save("video.mp4", File(fh), save=False)
    except video.VideoProcessingError as exc:
        Attachment.objects.filter(pk=attachment.pk).update(processing_status="failed")
        logger.info("attachment_video_failed attachment=%s reason=%s", attachment_id, exc)
        _announce(attachment)
        return "failed"
    stem = attachment.original_name.rsplit(".", 1)[0] if "." in attachment.original_name else attachment.original_name
    attachment.original_name = f"{stem[:190]}.mp4"
    attachment.content_type = "video/mp4"
    attachment.size = attachment.file.size
    attachment.width, attachment.height = out.width, out.height
    attachment.duration_seconds = round(out.duration, 2)
    attachment.processing_status = "ready"
    attachment.save()
    if original != attachment.file.name:
        attachment.file.storage.delete(original)
    _announce(attachment)
    return "ready"


def _announce(attachment):
    """If it was already sent, tell the chat it can be opened now (or that it failed)."""
    from .events import attachment_processed

    message = attachment.message if hasattr(attachment, "message") else None
    if message is not None:
        attachment.refresh_from_db()
        attachment_processed(message)
