"""
Your activity: what you've liked, commented on, viewed and marked Not interested, with
bulk clean-up, and time spent in the app. Everything here is only ever about yourself.
"""

from django.db.models import F
from drf_spectacular.utils import extend_schema
from rest_framework import generics
from rest_framework.pagination import CursorPagination
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.interactions.models import Comment
from apps.notifications.page_details import post_thumbnails
from apps.posts.models import Post
from apps.posts.selectors import visible_posts_for, with_viewer_state
from apps.posts.serializers import PostSerializer

from . import services
from .serializers import (
    CommentIdsSerializer,
    MyCommentSerializer,
    PostIdsSerializer,
    RemovedSerializer,
    UsageReportSerializer,
    UsageSummarySerializer,
)


def _by(field):
    class _Pagination(CursorPagination):
        ordering = (f"-{field}", "-id")
        page_size = 20
        page_size_query_param = "page_size"
        max_page_size = 50

    _Pagination.__name__ = f"{field.title().replace('_', '')}Pagination"
    return _Pagination


class _MyPosts(generics.ListAPIView):
    queryset = Post.objects.none()  # schema hint
    serializer_class = PostSerializer


@extend_schema(tags=["activity"])
class MyLikesView(_MyPosts):
    """Posts you've liked, most recent like first (posts you can no longer see are left out)."""

    pagination_class = _by("liked_at")

    def get_queryset(self):
        me = self.request.user
        qs = visible_posts_for(me).filter(likes__user=me).annotate(liked_at=F("likes__created_at"))
        return with_viewer_state(qs, me)


@extend_schema(tags=["activity"], request=PostIdsSerializer, responses=RemovedSerializer)
class RemoveLikesView(APIView):
    """Unlike up to 100 posts at once."""

    def post(self, request):
        ser = PostIdsSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        return Response({"removed": services.remove_likes(request.user, ser.validated_data["post_ids"])})


@extend_schema(tags=["activity"])
class MyCommentsView(generics.ListAPIView):
    """Your comments and replies, newest first, on posts you can still see."""

    queryset = Comment.objects.none()  # schema hint
    serializer_class = MyCommentSerializer
    pagination_class = _by("created_at")

    def get_queryset(self):
        me = self.request.user
        return (
            Comment.objects.filter(author=me, removed_at__isnull=True, post__in=visible_posts_for(me).values("pk"))
            .select_related("author", "post__author")
            .prefetch_related("mentions__user")
        )

    def paginate_queryset(self, queryset):
        self._page = super().paginate_queryset(queryset)
        return self._page

    def get_serializer_context(self):
        context = super().get_serializer_context()
        page = getattr(self, "_page", None)
        if page is not None:
            context["thumbnails"] = post_thumbnails(self.request.user, {comment.post_id for comment in page})
        return context


@extend_schema(tags=["activity"], request=CommentIdsSerializer, responses=RemovedSerializer)
class RemoveCommentsView(APIView):
    """Delete up to 100 of your comments at once (replies to them go too)."""

    def post(self, request):
        ser = CommentIdsSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        return Response({"removed": services.remove_comments(request.user, ser.validated_data["comment_ids"])})


@extend_schema(tags=["activity"])
class RecentlyViewedView(_MyPosts):
    """Posts you've seen recently (kept VIEW_RETENTION_DAYS). DELETE forgets them all."""

    pagination_class = _by("viewed_at")

    def get_queryset(self):
        me = self.request.user
        qs = visible_posts_for(me).filter(views__viewer=me).annotate(viewed_at=F("views__last_viewed_at"))
        return with_viewer_state(qs, me)

    @extend_schema(responses=RemovedSerializer)
    def delete(self, request):
        return Response({"removed": services.clear_viewed(request.user)})


@extend_schema(tags=["activity"])
class NotInterestedView(_MyPosts):
    """Posts you marked Not interested, newest first. Undo one with DELETE posts/{id}/hide/."""

    pagination_class = _by("hidden_at")

    def get_queryset(self):
        me = self.request.user
        qs = visible_posts_for(me).filter(hidden_by__user=me).annotate(hidden_at=F("hidden_by__created_at"))
        return with_viewer_state(qs, me)


@extend_schema(tags=["activity"])
class TimeSpentView(APIView):
    """Time in the app over the last 7 days, with your daily limit and break reminder (set in me/settings/)."""

    @extend_schema(responses=UsageSummarySerializer)
    def get(self, request):
        return Response(UsageSummarySerializer(services.usage_summary(request.user)).data)

    @extend_schema(request=UsageReportSerializer, responses=UsageSummarySerializer)
    def post(self, request):
        """The app reports its running total for the day (every few minutes and when it goes to the background).

        The answer's seven days end at the reported date.
        """
        ser = UsageReportSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        row = services.report_usage(request.user, **ser.validated_data)
        return Response(UsageSummarySerializer(services.usage_summary(request.user, today=row.date)).data)
