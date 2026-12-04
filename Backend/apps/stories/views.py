from django.contrib.auth import get_user_model
from django.db.models import OuterRef, Subquery
from django.shortcuts import get_object_or_404
from drf_spectacular.utils import extend_schema
from rest_framework import generics, status
from rest_framework.exceptions import NotFound, PermissionDenied
from rest_framework.pagination import CursorPagination
from rest_framework.parsers import FormParser, MultiPartParser
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.messaging.serializers import MessageSerializer
from apps.social_graph.selectors import has_blocked

from . import services
from .models import Story, StoryReaction, StoryView
from .selectors import tray_authors_for, visible_stories_for
from .serializers import (
    ReactionSerializer,
    StoryCreateSerializer,
    StoryReplySerializer,
    StorySerializer,
    StoryViewerSerializer,
    TrayEntrySerializer,
)

User = get_user_model()


class OldestFirst(CursorPagination):
    ordering = ("created_at", "id")
    page_size = 50
    page_size_query_param = "page_size"
    max_page_size = 100


class NewestViewFirst(CursorPagination):
    ordering = ("-viewed_at", "-id")
    page_size = 50
    page_size_query_param = "page_size"
    max_page_size = 100


def _get_visible_story(request, story_id):
    story = visible_stories_for(request.user).filter(pk=story_id).first()
    if story is None:
        raise NotFound("Story not found.")  # also covers expired stories
    return story


@extend_schema(tags=["stories"])
class StoryCreateView(APIView):
    parser_classes = [MultiPartParser, FormParser]
    throttle_scope = "uploads"

    @extend_schema(request={"multipart/form-data": StoryCreateSerializer}, responses={201: StorySerializer})
    def post(self, request):
        ser = StoryCreateSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        story = services.create_story(author=request.user, **ser.validated_data)
        story = _get_visible_story(request, story.pk)
        return Response(StorySerializer(story, context={"request": request}).data, status=status.HTTP_201_CREATED)


@extend_schema(tags=["stories"], responses=TrayEntrySerializer(many=True))
class StoryTrayView(APIView):
    """The story circles on Home: me first, then accounts with unseen stories, newest first."""

    def get(self, request):
        groups = {}
        for story in tray_authors_for(request.user).order_by("created_at"):
            g = groups.setdefault(
                story.author_id, {"user": story.author, "has_unseen": False, "latest_at": None, "story_count": 0}
            )
            g["story_count"] += 1
            g["latest_at"] = story.created_at
            g["has_unseen"] |= not story.viewer_has_seen and story.author_id != request.user.pk
        entries = sorted(
            groups.values(),
            key=lambda g: (g["user"].pk != request.user.pk, not g["has_unseen"], -g["latest_at"].timestamp()),
        )
        return Response(TrayEntrySerializer(entries, many=True, context={"request": request}).data)


@extend_schema(tags=["stories"])
class UserStoriesView(generics.ListAPIView):
    """A user's active stories in viewing order (oldest first)."""

    queryset = Story.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = StorySerializer
    pagination_class = OldestFirst

    def get_queryset(self):
        owner = get_object_or_404(User, username__iexact=self.kwargs["username"], is_active=True)
        if has_blocked(owner, self.request.user):
            raise NotFound("User not found.")
        return visible_stories_for(self.request.user).filter(author=owner)


@extend_schema(tags=["stories"])
class StoryDetailView(APIView):
    @extend_schema(responses=StorySerializer)
    def get(self, request, story_id):
        story = _get_visible_story(request, story_id)
        return Response(StorySerializer(story, context={"request": request}).data)

    @extend_schema(responses={204: None})
    def delete(self, request, story_id):
        story = _get_visible_story(request, story_id)
        if story.author_id != request.user.pk:
            raise PermissionDenied("You can only delete your own stories.")
        services.delete_story(story)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["stories"], request=None, responses={204: None})
class StoryMarkViewedView(APIView):
    def post(self, request, story_id):
        services.mark_viewed(_get_visible_story(request, story_id), request.user)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["stories"])
class StoryViewersView(generics.ListAPIView):
    """Who viewed my story (author only), with their reaction if any."""

    queryset = StoryView.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = StoryViewerSerializer
    pagination_class = NewestViewFirst

    def get_queryset(self):
        story = _get_visible_story(self.request, self.kwargs["story_id"])
        if story.author_id != self.request.user.pk:
            raise PermissionDenied("Only the author can see viewers.")
        reaction = StoryReaction.objects.filter(story=story, user=OuterRef("viewer")).values("emoji")[:1]
        return (
            StoryView.objects.filter(story=story, viewer__is_active=True)
            .select_related("viewer")
            .annotate(reaction=Subquery(reaction))
        )


@extend_schema(tags=["stories"])
class StoryReactView(APIView):
    @extend_schema(request=ReactionSerializer, responses=ReactionSerializer)
    def post(self, request, story_id):
        story = _get_visible_story(request, story_id)
        ser = ReactionSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        reaction = services.react(story, request.user, ser.validated_data["emoji"])
        return Response(ReactionSerializer(reaction).data)

    @extend_schema(responses={204: None})
    def delete(self, request, story_id):
        story = Story.objects.filter(pk=story_id).first()
        if story is not None:
            services.unreact(story, request.user)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["stories"], request=StoryReplySerializer, responses={201: MessageSerializer})
class StoryReplyView(APIView):
    """Reply to a story: sent to the author as a direct message linked to the story."""

    throttle_scope = "messages"

    def post(self, request, story_id):
        story = _get_visible_story(request, story_id)
        ser = StoryReplySerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        message = services.reply(story, request.user, **ser.validated_data)
        data = MessageSerializer(message, context={"request": request, "viewer": request.user}).data
        return Response(data, status=status.HTTP_201_CREATED)
