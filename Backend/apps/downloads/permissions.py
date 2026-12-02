"""
Single place that decides what a viewer may do with a post's media.
Used by the download endpoints and by the long-press action sheet.
"""

from dataclasses import dataclass

from django.conf import settings

from apps.posts.models import Post


@dataclass(frozen=True)
class Decision:
    allowed: bool
    reason: str = ""


ALLOW = Decision(True)


def can_download_media(viewer, post) -> Decision:
    if post.author_id == viewer.pk:
        return ALLOW
    if not post.media.exists():
        return Decision(False, "no_media")
    if not post.allow_downloads:
        return Decision(False, "creator_disabled_downloads")
    return ALLOW


def get_audio(post):
    link = getattr(post, "reel_audio", None) if post.kind == Post.Kind.REEL else None
    return link.audio if link else None


def can_download_audio(viewer, post) -> Decision:
    audio = get_audio(post)
    if audio is None or not audio.file:
        return Decision(False, "no_audio")
    if not audio.is_original:
        return Decision(False, "audio_not_licensed_for_export")
    if audio.creator_id == viewer.pk:
        return ALLOW
    if not audio.allow_download:
        return Decision(False, "creator_disabled_audio_download")
    return ALLOW


def can_translate_caption(post) -> Decision:
    if settings.TRANSLATION_PROVIDER == "disabled":
        return Decision(False, "translation_unavailable")
    if not post.caption.strip():
        return Decision(False, "no_caption")
    return ALLOW


def can_find_similar(post) -> Decision:
    """Visual search needs an image or a processed video thumbnail."""
    media = list(post.media.all())
    if not media:
        return Decision(False, "no_media")
    if any(m.media_type == "image" or m.thumbnail for m in media):
        return ALLOW
    return Decision(False, "media_not_ready")


def post_actions(viewer, post):
    """Everything the long-press sheet may show, with enabled flags and reasons."""
    is_own = post.author_id == viewer.pk
    own = Decision(False, "own_post") if is_own else ALLOW
    decisions = [
        ("save", ALLOW),
        ("download_media", can_download_media(viewer, post)),
        ("download_audio", can_download_audio(viewer, post)),
        ("translate_caption", can_translate_caption(post)),
        ("find_similar", can_find_similar(post)),
        ("share", ALLOW),
        ("report", own),
        ("not_interested", own),
    ]
    return [{"action": name, "enabled": d.allowed, "reason": d.reason or None} for name, d in decisions]
