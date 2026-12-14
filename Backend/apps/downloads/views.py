import mimetypes

from django.contrib.auth import get_user_model
from django.http import FileResponse
from drf_spectacular.utils import extend_schema
from rest_framework.exceptions import NotFound, PermissionDenied
from rest_framework.permissions import AllowAny
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.posts.models import PostMedia
from apps.posts.selectors import get_visible_post_or_none
from apps.posts.views import get_post_for_viewer
from apps.reels.models import Audio

from . import signing
from .models import DownloadEvent
from .permissions import can_download_audio, can_download_media, get_audio, post_actions
from .serializers import DownloadLinkSerializer, PostActionSerializer

User = get_user_model()


def _deny(decision):
    raise PermissionDenied({"detail": "Download isn't allowed for this content.", "reason": decision.reason})


def _ext(name):
    return name.rsplit(".", 1)[-1] if "." in name else "bin"


@extend_schema(tags=["downloads"], request=None, responses=DownloadLinkSerializer)
class MediaDownloadView(APIView):
    """Get short-lived links to download a post's media (if the creator allows it)."""

    throttle_scope = "downloads"

    def post(self, request, post_id):
        post = get_post_for_viewer(request, post_id)
        decision = can_download_media(request.user, post)
        if not decision.allowed:
            _deny(decision)
        items = []
        for m in post.media.all():
            filename = f"vyra_{post.author.username}_{str(post.pk)[:8]}_{m.position + 1}.{_ext(m.file.name)}"
            url = signing.signed_url(
                request, m.file, user_id=request.user.pk, kind="media", object_id=m.pk, filename=filename
            )
            items.append({"media_id": m.pk, "media_type": m.media_type, "url": url, "filename": filename})
        DownloadEvent.objects.create(user=request.user, kind=DownloadEvent.Kind.MEDIA, post=post)
        return Response(
            {"items": items, "expires_in": signing.link_ttl(), "attribution": f"@{post.author.username} on VYRA"}
        )


@extend_schema(tags=["downloads"], request=None, responses=DownloadLinkSerializer)
class AudioDownloadView(APIView):
    """Audio-only download of a reel's original sound (creator permission required)."""

    throttle_scope = "downloads"

    def post(self, request, post_id):
        post = get_post_for_viewer(request, post_id)
        decision = can_download_audio(request.user, post)
        if not decision.allowed:
            _deny(decision)
        audio = get_audio(post)
        DownloadEvent.objects.create(user=request.user, kind=DownloadEvent.Kind.AUDIO, post=post, audio=audio)
        filename = f"vyra_{audio.pk}.m4a"
        url = signing.signed_url(
            request, audio.file, user_id=request.user.pk, kind="audio", object_id=audio.pk, filename=filename
        )
        return Response(
            {
                "items": [{"media_id": None, "media_type": "audio", "url": url, "filename": filename}],
                "expires_in": signing.link_ttl(),
                "attribution": f"{audio.title} — @{audio.creator.username} on VYRA",
            }
        )


@extend_schema(tags=["downloads"], responses=PostActionSerializer(many=True))
class PostActionsView(APIView):
    """Which long-press actions to show for this post, and why any are disabled."""

    def get(self, request, post_id):
        post = get_post_for_viewer(request, post_id)
        return Response(post_actions(request.user, post))


@extend_schema(exclude=True)
class SignedFileView(APIView):
    """Streams a file for a valid, unexpired signed token (local storage only)."""

    permission_classes = [AllowAny]
    authentication_classes = []

    @staticmethod
    def _authorized_file(user, kind, object_id):
        """Re-check permission at download time: the creator may have changed settings."""
        if kind == "media":
            media = PostMedia.objects.filter(pk=object_id, post__isnull=False).first()
            post = get_visible_post_or_none(user, media.post_id) if media else None
            return media.file if post and can_download_media(user, post).allowed else None
        audio = Audio.objects.filter(pk=object_id).select_related("original_reel").first()
        if audio is None:
            return None
        link = audio.reel_links.first()
        post = get_visible_post_or_none(user, link.reel_id) if link else None
        if post is None and audio.creator_id != user.pk:
            return None
        if audio.creator_id != user.pk and not (audio.is_original and audio.allow_download):
            return None
        return audio.file or None

    def get(self, request, token):
        from django.core import signing as dj_signing

        try:
            data = signing.read_token(token)
        except dj_signing.BadSignature as exc:  # includes SignatureExpired
            raise NotFound("This download link is invalid or has expired.") from exc
        user = User.objects.filter(pk=data["u"], is_active=True).first()
        field = self._authorized_file(user, data["k"], data["o"]) if user else None
        if not field:
            raise NotFound("File not found.")
        content_type = mimetypes.guess_type(field.name)[0] or "application/octet-stream"
        return FileResponse(
            field.open("rb"), as_attachment=True, filename=field.name.rsplit("/", 1)[-1], content_type=content_type
        )
