from django.shortcuts import get_object_or_404
from drf_spectacular.utils import OpenApiParameter, extend_schema
from rest_framework import generics
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.accounts.models import User
from apps.accounts.serializers import UserSummarySerializer
from apps.communities.models import Community
from apps.communities.serializers import CommunitySerializer
from apps.posts.models import Hashtag, Post
from apps.posts.selectors import with_viewer_state
from apps.posts.serializers import PostSerializer
from common.pagination import RankedPagination

from . import explore, selectors
from .models import Topic
from .serializers import (
    ExplorePostSerializer,
    ExploreReelSerializer,
    HashtagResultSerializer,
    SearchTopSerializer,
    TopicSerializer,
    TrendingHashtagSerializer,
)

Q_PARAM = OpenApiParameter("q", str, description="2-100 characters. '#tag' searches a hashtag, '@name' people.")
REFRESH = OpenApiParameter("refresh", bool, description="Page 1 only: re-rank instead of using the cached order.")
TOP_N = {"users": 5, "hashtags": 5, "communities": 5, "posts": 10}


class _Search(generics.ListAPIView):
    pagination_class = RankedPagination
    throttle_scope = "search"

    def query(self):
        return self.request.query_params.get("q", "")

    @extend_schema(parameters=[Q_PARAM])
    def get(self, request, *args, **kwargs):
        return super().get(request, *args, **kwargs)


@extend_schema(tags=["search"])
class SearchUsersView(_Search):
    """People. Typo-tolerant on PostgreSQL; exact matches and accounts you follow first."""

    serializer_class = UserSummarySerializer
    queryset = User.objects.none()  # schema hint

    def get_queryset(self):
        return selectors.search_users(self.request.user, self.query())


@extend_schema(tags=["search"])
class SearchHashtagsView(_Search):
    """Hashtags with their public post counts (tags only used on private posts never appear)."""

    serializer_class = HashtagResultSerializer
    queryset = Hashtag.objects.none()  # schema hint

    def get_queryset(self):
        return selectors.search_hashtags(self.request.user, self.query())


@extend_schema(tags=["search"])
class SearchCommunitiesView(_Search):
    serializer_class = CommunitySerializer
    queryset = Community.objects.none()  # schema hint

    def get_queryset(self):
        return selectors.search_communities(self.request.user, self.query())


@extend_schema(tags=["search"])
class SearchPostsView(_Search):
    """Posts you can see whose caption matches, or that carry the hashtag."""

    serializer_class = PostSerializer
    queryset = Post.objects.none()  # schema hint

    def get_queryset(self):
        return selectors.search_posts(self.request.user, self.query())


@extend_schema(tags=["search"], parameters=[Q_PARAM], responses=SearchTopSerializer)
class SearchTopView(APIView):
    """'Top' results for the search screen: a few people, hashtags, communities and posts."""

    throttle_scope = "search"

    def get(self, request):
        raw, viewer = request.query_params.get("q", ""), request.user
        data = {
            "query": selectors.clean_query(raw),
            "users": selectors.search_users(viewer, raw)[: TOP_N["users"]],
            "hashtags": selectors.search_hashtags(viewer, raw)[: TOP_N["hashtags"]],
            "communities": selectors.search_communities(viewer, raw)[: TOP_N["communities"]],
            "posts": selectors.search_posts(viewer, raw)[: TOP_N["posts"]],
        }
        return Response(SearchTopSerializer(data, context={"request": request}).data)


# --- explore ------------------------------------------------------------------------
class _Ranked(generics.ListAPIView):
    """Pages over a pre-ranked id list, re-checking visibility for every page."""

    queryset = Post.objects.none()  # schema hint
    pagination_class = RankedPagination
    serializer_class = ExplorePostSerializer
    kind = "for_you"

    def topic(self):
        return None

    @extend_schema(parameters=[REFRESH])
    def get(self, request, *args, **kwargs):
        return super().get(request, *args, **kwargs)

    def list(self, request, *args, **kwargs):
        refresh = request.query_params.get("refresh") in ("1", "true") and request.query_params.get("page", "1") == "1"
        order = explore.ranked(request.user, self.kind, topic=self.topic(), refresh=refresh)
        page = self.paginate_queryset(order)
        reasons = dict(page)
        qs = selectors.searchable_posts(request.user).filter(pk__in=reasons)  # mutes/hides apply at once
        if self.kind == "reels":
            qs = qs.select_related("reel_audio__audio__creator")
        posts = {p.pk: p for p in with_viewer_state(qs, request.user)}
        items = [posts[pk] for pk, _ in page if pk in posts]  # skip anything that became hidden since ranking
        context = {**self.get_serializer_context(), "reasons": reasons}
        return self.get_paginated_response(self.get_serializer_class()(items, many=True, context=context).data)


@extend_schema(tags=["explore"])
class ForYouView(_Ranked):
    """Explore 'For You': popular public posts from accounts you don't follow yet, ranked with your interests."""


@extend_schema(tags=["explore"])
class TrendingPostsView(_Ranked):
    """Explore 'Trending': what's picking up fastest in the last TRENDING_WINDOW_HOURS (not personalized)."""

    kind = "trending"


@extend_schema(tags=["explore"])
class PopularReelsView(_Ranked):
    serializer_class = ExploreReelSerializer
    kind = "reels"


@extend_schema(tags=["explore"])
class TopicPostsView(_Ranked):
    """A topic tab (Music, Gaming, ...): ranked posts carrying any of the topic's hashtags."""

    kind = "topic"

    @extend_schema(operation_id="explore_topic_posts", parameters=[REFRESH])
    def get(self, request, *args, **kwargs):
        return super().get(request, *args, **kwargs)

    def topic(self):
        return get_object_or_404(Topic, slug=self.kwargs["slug"], is_active=True)


@extend_schema(tags=["explore"])
class TopicListView(generics.ListAPIView):
    """Topic tabs after 'For You' and 'Trending', in display order."""

    serializer_class = TopicSerializer
    pagination_class = None
    queryset = Topic.objects.filter(is_active=True)


@extend_schema(tags=["explore"], responses=TrendingHashtagSerializer(many=True))
class TrendingHashtagsView(APIView):
    """Hashtag tiles: used by the most different accounts recently, with total post counts and a cover."""

    def get(self, request):
        tags = explore.trending_hashtags()
        covers = explore.hashtag_covers(request.user, [t["name"] for t in tags])
        context = {"request": request, "covers": covers}
        return Response(TrendingHashtagSerializer(tags, many=True, context=context).data)
