from drf_spectacular.utils import extend_schema
from rest_framework.exceptions import PermissionDenied
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.posts.views import get_post_for_viewer

from . import selectors, services
from .serializers import (
    PostInsightsSerializer,
    RecordViewsResultSerializer,
    RecordViewsSerializer,
    ShareResultSerializer,
    ShareSerializer,
)


@extend_schema(tags=["insights"], request=RecordViewsSerializer, responses=RecordViewsResultSerializer)
class RecordViewsView(APIView):
    """
    Report posts that were on screen, in batches of up to 50: a post at least half visible
    for a second, a reel once it has played for a second. Counts each person once per post.
    """

    throttle_scope = "views"

    def post(self, request):
        ser = RecordViewsSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        counted = services.record_views(request.user, ser.validated_data["post_ids"], ser.validated_data["source"])
        return Response({"counted": counted})


@extend_schema(tags=["insights"], request=ShareSerializer, responses=ShareResultSerializer)
class SharePostView(APIView):
    """Call when someone shares a post outside VYRA or copies its link; returns the link to share."""

    throttle_scope = "shares"

    def post(self, request, post_id):
        post = get_post_for_viewer(request, post_id, include_own_archived=False)
        ser = ShareSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        services.record_share(request.user, post, ser.validated_data["channel"])
        return Response({"share_url": services.share_url(post)})


@extend_schema(tags=["insights"], responses=PostInsightsSerializer)
class PostInsightsView(APIView):
    """Your post's numbers: views, saves, shares by channel and where recent views came from. Author only."""

    def get(self, request, post_id):
        post = get_post_for_viewer(request, post_id)
        if post.author_id != request.user.pk:
            raise PermissionDenied("Only the author can see a post's insights.")
        return Response(PostInsightsSerializer(selectors.post_insights(post)).data)
