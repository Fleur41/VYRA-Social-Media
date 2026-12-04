from drf_spectacular.utils import OpenApiParameter, extend_schema
from rest_framework.response import Response
from rest_framework.views import APIView

from common.pagination import RankedPagination

from . import explain, services
from .feeds import page_posts
from .serializers import RecommendationSummarySerializer, ResetSerializer

ORDER = OpenApiParameter(
    "order",
    str,
    enum=["ranked", "latest"],
    description="ranked: relevance + recency + diversity (?page=). latest: newest first (?cursor=). "
    "Just follow `next`.",
)
REFRESH = OpenApiParameter("refresh", bool, description="Ranked, page 1 only: re-rank instead of the cached order.")
PAGE = OpenApiParameter("page", int, description="Ranked order only")


def wants_refresh(request):
    return request.query_params.get("refresh") in ("1", "true") and request.query_params.get("page", "1") == "1"


def ranked_response(view, request, order, *, reels=False):
    """Serve one page of a pre-ranked [(post_id, reason)] list with reasons attached."""
    paginator = RankedPagination()
    page = paginator.paginate_queryset(order, request, view)
    reasons = dict(page)
    items = page_posts(request.user, page, reels=reels)
    context = {**view.get_serializer_context(), "reasons": reasons}
    return paginator.get_paginated_response(view.get_serializer_class()(items, many=True, context=context).data)


@extend_schema(tags=["recommendations"], responses=RecommendationSummarySerializer)
class RecommendationSummaryView(APIView):
    """What shapes your recommendations right now, and what is never used. Change settings in me/settings/."""

    def get(self, request):
        return Response(RecommendationSummarySerializer(explain.summary(request.user)).data)


@extend_schema(tags=["recommendations"], request=ResetSerializer, responses=RecommendationSummarySerializer)
class ResetRecommendationsView(APIView):
    """Reset recommendations: past activity stops shaping Home, Reels and Explore from now on."""

    def post(self, request):
        ser = ResetSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        services.reset_recommendations(request.user, **ser.validated_data)
        request.user.refresh_from_db()
        return Response(RecommendationSummarySerializer(explain.summary(request.user)).data)
