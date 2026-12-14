from celery import shared_task

from apps.posts.models import Post, PostMedia


@shared_task(bind=True, max_retries=10, default_retry_delay=15)
def create_original_audio(self, reel_id, allow_reuse=True):
    """Waits for the reel's video to finish processing, then extracts its audio."""
    from apps.posts.video import VideoProcessingError

    from .services import build_original_audio

    reel = Post.objects.filter(pk=reel_id, kind=Post.Kind.REEL).select_related("author").first()
    if reel is None:
        return None
    media = reel.media.first()
    if media and media.processing_status == PostMedia.ProcessingStatus.PENDING:
        raise self.retry()
    try:
        audio = build_original_audio(reel, allow_reuse=allow_reuse)
    except VideoProcessingError:
        return None
    return str(audio.pk) if audio else None


@shared_task(bind=True, max_retries=10, default_retry_delay=15)
def apply_reused_audio(self, reel_id):
    """Waits for the reel's video to finish processing, then gives it the sound it reuses."""
    from apps.posts.video import VideoProcessingError

    from .services import apply_reused_audio as apply

    reel = Post.objects.filter(pk=reel_id, kind=Post.Kind.REEL).select_related("reel_audio__audio").first()
    if reel is None:
        return None
    media = reel.media.first()
    if media and media.processing_status == PostMedia.ProcessingStatus.PENDING:
        raise self.retry()
    try:
        return apply(reel)
    except VideoProcessingError:
        # The reel keeps its own sound; the attribution stays.
        return False
