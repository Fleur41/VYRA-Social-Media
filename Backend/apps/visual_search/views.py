from django.core.exceptions import ValidationError as DjangoValidationError
from drf_spectacular.utils import extend_schema
from rest_framework import serializers
from rest_framework.exceptions import ValidationError
from rest_framework.parsers import FormParser, MultiPartParser
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.posts.selectors import visible_posts_for, with_viewer_state
from apps.posts.serializers import PostSerializer
from apps.posts.services import extract_hashtags
from apps.posts.views import get_post_for_viewer
from common.validators import validate_image_file

from .hashing import dhash
from .index import candidate_media, get_index
from .serializers import ImageQuerySerializer, SimilarResponseSerializer

RESULT_LIMIT = 30
NOTICE_STORED = "Matches are based on public posts you're allowed to see."
NOTICE_UPLOAD = "Your image was analysed in memory to find similar posts and was not saved."


def _respond(request, fingerprint, *, mode, exclude_post_id=None, notice, seed_caption=""):
    from apps.analytics.counters import count

    count("visual_searches", mode)
    visible = visible_posts_for(request.user)
    matches = get_index().search(fingerprint, candidate_media(visible, exclude_post_id), RESULT_LIMIT)
    posts = {str(p.pk): p for p in with_viewer_state(visible.filter(pk__in=[m.post_id for m in matches]), request.user)}
    results = [
        {
            "similarity": round(1 - m.distance / 64, 3),
            "matched_media_id": m.media_id,
            "post": PostSerializer(posts[m.post_id], context={"request": request}).data,
        }
        for m in matches
        if m.post_id in posts
    ]
    tags = extract_hashtags(seed_caption)
    for r in results:
        for t in r["post"]["hashtags"]:
            if t not in tags:
                tags.append(t)
    return Response({"results": results, "related_hashtags": tags[:10], "privacy_notice": notice})


@extend_schema(tags=["visual search"], responses=SimilarResponseSerializer)
class SimilarToPostView(APIView):
    """'Find similar' from a post's image or video thumbnail."""

    throttle_scope = "visual_search"

    def get(self, request, post_id):
        post = get_post_for_viewer(request, post_id)
        fingerprints = [m.phash for m in post.media.all() if m.phash]
        if not fingerprints:
            raise ValidationError({"detail": "This post's media can't be searched yet."})
        return _respond(
            request,
            fingerprints[0],
            mode="post",
            exclude_post_id=post.pk,
            notice=NOTICE_STORED,
            seed_caption=post.caption,
        )


@extend_schema(tags=["visual search"])
class SimilarToImageView(APIView):
    """Search with your own photo/frame. The image is never stored."""

    parser_classes = [MultiPartParser, FormParser]
    throttle_scope = "visual_search"

    @extend_schema(request={"multipart/form-data": ImageQuerySerializer}, responses=SimilarResponseSerializer)
    def post(self, request):
        ser = ImageQuerySerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        image = ser.validated_data["image"]
        try:
            validate_image_file(image)
        except DjangoValidationError as exc:
            raise serializers.ValidationError({"image": exc.messages}) from exc
        return _respond(request, dhash(image), mode="image", notice=NOTICE_UPLOAD)
