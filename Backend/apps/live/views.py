from dataclasses import asdict

from django.shortcuts import get_object_or_404
from drf_spectacular.utils import OpenApiParameter, extend_schema
from rest_framework import generics, status
from rest_framework.exceptions import NotFound, PermissionDenied
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.communities.models import Community
from apps.social_graph.selectors import blocked_user_ids
from common.pagination import DefaultCursorPagination

from . import selectors, services
from .models import LiveComment, LiveSession, LiveViewer
from .serializers import (
    LiveCommentSerializer,
    LiveCommentWriteSerializer,
    LiveCreateSerializer,
    LiveJoinSerializer,
    LiveSessionSerializer,
    LiveUpdateSerializer,
    LiveViewerSerializer,
)

TAGS = ["live"]


class SoonestFirstPagination(DefaultCursorPagination):
    ordering = ("scheduled_for", "id")


def _joined(session, creds):
    return {"session": LiveSessionSerializer(session).data, "credentials": asdict(creds)}


@extend_schema(
    tags=TAGS,
    parameters=[
        OpenApiParameter("status", str, enum=["live", "scheduled"], description="Default: live"),
        OpenApiParameter("community", str, description="Community slug"),
        OpenApiParameter("host", str, description="Username"),
    ],
)
class LiveListCreateView(generics.ListAPIView):
    """Lives on air now (or coming up), or set one up. Going live is a separate step (start)."""

    queryset = LiveSession.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = LiveSessionSerializer

    def get_throttles(self):
        self.throttle_scope = "lives" if self.request.method == "POST" else None
        return super().get_throttles()

    @property
    def paginator(self):
        if not hasattr(self, "_paginator"):
            planned = self.request is not None and self.request.query_params.get("status") == "scheduled"
            self._paginator = SoonestFirstPagination() if planned else DefaultCursorPagination()
        return self._paginator

    def get_queryset(self):
        params = self.request.query_params
        if params.get("status") == "scheduled":
            qs = selectors.planned_sessions(self.request.user)
        else:
            qs = selectors.watchable_sessions(self.request.user).filter(status=LiveSession.Status.LIVE)
        if community := params.get("community"):
            qs = qs.filter(community__slug=community.lower())
        if host := params.get("host"):
            qs = qs.filter(host__username__iexact=host)
        return qs

    @extend_schema(request=LiveCreateSerializer, responses={201: LiveSessionSerializer})
    def post(self, request):
        ser = LiveCreateSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        data = dict(ser.validated_data)
        community = None
        if slug := data.pop("community", None):
            community = Community.objects.filter(slug=slug.lower(), is_suspended=False).first()
            if community is None:
                raise NotFound("Community not found.")
        session = services.create_session(request.user, community=community, **data)
        return Response(LiveSessionSerializer(session).data, status=status.HTTP_201_CREATED)


@extend_schema(tags=TAGS)
class LiveDetailView(APIView):
    @extend_schema(responses=LiveSessionSerializer)
    def get(self, request, session_id):
        return Response(LiveSessionSerializer(selectors.get_session(request.user, session_id)).data)

    @extend_schema(request=LiveUpdateSerializer, responses=LiveSessionSerializer)
    def patch(self, request, session_id):
        session = selectors.get_session(request.user, session_id)
        ser = LiveUpdateSerializer(data=request.data, partial=True)
        ser.is_valid(raise_exception=True)
        return Response(
            LiveSessionSerializer(services.update_session(request.user, session, **ser.validated_data)).data
        )

    @extend_schema(responses={204: None}, description="Cancel a live that hasn't started.")
    def delete(self, request, session_id):
        services.cancel_session(request.user, selectors.get_session(request.user, session_id))
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=TAGS, request=None, responses=LiveJoinSerializer)
class LiveStartView(APIView):
    """Host: go live (or reconnect). Returns publisher credentials for the media server."""

    def post(self, request, session_id):
        session, creds = services.start(request.user, selectors.get_session(request.user, session_id))
        return Response(_joined(session, creds))


@extend_schema(tags=TAGS, request=None, responses=LiveSessionSerializer)
class LiveReminderView(APIView):
    """A push shortly before a planned live, and one when it starts, also for people who don't follow the host."""

    def post(self, request, session_id):
        services.add_reminder(request.user, selectors.get_session(request.user, session_id))
        return Response(LiveSessionSerializer(selectors.get_session(request.user, session_id)).data)

    def delete(self, request, session_id):
        services.remove_reminder(request.user, selectors.get_session(request.user, session_id))
        return Response(LiveSessionSerializer(selectors.get_session(request.user, session_id)).data)


@extend_schema(tags=TAGS, request=None, responses=LiveSessionSerializer)
class LiveEndView(APIView):
    def post(self, request, session_id):
        session = services.end(request.user, selectors.get_session(request.user, session_id))
        return Response(LiveSessionSerializer(session).data)


@extend_schema(tags=TAGS, request=None, responses=LiveJoinSerializer)
class LiveJoinView(APIView):
    """Watch. Returns watch-only credentials; viewers can't publish audio or video."""

    def post(self, request, session_id):
        session, creds = services.join(request.user, selectors.get_session(request.user, session_id))
        return Response(_joined(session, creds))


@extend_schema(tags=TAGS, request=None, responses={204: None})
class LiveLeaveView(APIView):
    def post(self, request, session_id):
        services.leave(request.user, selectors.get_session(request.user, session_id))
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=TAGS)
class LiveViewerListView(generics.ListAPIView):
    """Host only: who's watching now."""

    queryset = LiveViewer.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = LiveViewerSerializer

    def get_queryset(self):
        session = selectors.get_session(self.request.user, self.kwargs["session_id"])
        if session.host_id != self.request.user.pk:
            raise PermissionDenied("Only the host can see who's watching.")
        return LiveViewer.objects.filter(session=session, left_at__isnull=True, is_removed=False).select_related("user")


@extend_schema(tags=TAGS, request=None, responses={204: None})
class LiveViewerRemoveView(APIView):
    """Host: remove someone from this live. They can't rejoin it."""

    def post(self, request, session_id, username):
        services.remove_viewer(request.user, selectors.get_session(request.user, session_id), username)
        return Response(status=status.HTTP_204_NO_CONTENT)


class OldestFirstPagination(DefaultCursorPagination):
    ordering = ("created_at", "id")


@extend_schema(tags=TAGS)
class LiveCommentListCreateView(generics.ListAPIView):
    """Live chat, oldest first. New comments also arrive as `live.comment` socket events."""

    queryset = LiveComment.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = LiveCommentSerializer
    pagination_class = OldestFirstPagination

    def get_throttles(self):
        self.throttle_scope = "live_comments" if self.request.method == "POST" else None
        return super().get_throttles()

    def get_queryset(self):
        session = selectors.get_session(self.request.user, self.kwargs["session_id"])
        return (
            LiveComment.objects.filter(session=session, removed_at__isnull=True, author__is_active=True)
            .exclude(author_id__in=blocked_user_ids(self.request.user))
            .select_related("author")
        )

    @extend_schema(request=LiveCommentWriteSerializer, responses={201: LiveCommentSerializer})
    def post(self, request, session_id):
        session = selectors.get_session(request.user, session_id)
        ser = LiveCommentWriteSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        comment = services.post_comment(request.user, session, ser.validated_data["body"])
        return Response(LiveCommentSerializer(comment).data, status=status.HTTP_201_CREATED)


@extend_schema(tags=TAGS, responses={204: None})
class LiveCommentDetailView(APIView):
    def delete(self, request, comment_id):
        comment = get_object_or_404(LiveComment.objects.select_related("session"), pk=comment_id)
        selectors.get_session(request.user, comment.session_id)  # 404 unless the viewer can see the live
        services.delete_comment(request.user, comment)
        return Response(status=status.HTTP_204_NO_CONTENT)
