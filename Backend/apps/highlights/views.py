from django.contrib.auth import get_user_model
from django.shortcuts import get_object_or_404
from drf_spectacular.utils import extend_schema
from rest_framework import generics, status
from rest_framework.exceptions import NotFound, PermissionDenied
from rest_framework.pagination import CursorPagination
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.social_graph.selectors import can_view_profile_content, has_blocked
from apps.stories.models import Story
from apps.stories.serializers import StorySerializer

from . import selectors, services
from .models import Highlight
from .serializers import (
    HighlightCreateSerializer,
    HighlightDetailSerializer,
    HighlightSerializer,
    HighlightUpdateSerializer,
    StoryIdsSerializer,
)

User = get_user_model()


def _context(request, owner):
    from apps.social_graph.selectors import hides_story_from

    ok = selectors.can_see_close_friends(request.user, owner)
    hidden = owner.pk != request.user.pk and hides_story_from(owner, request.user)
    return {
        "request": request,
        "visible_items": lambda h: selectors.visible_items(h.items.all(), close_friends_ok=ok, hidden=hidden),
    }


def _profile_owner(request, username):
    owner = get_object_or_404(User, username__iexact=username, is_active=True)
    if has_blocked(owner, request.user):
        raise NotFound("User not found.")
    if not can_view_profile_content(request.user, owner):
        raise PermissionDenied("This account is private.")
    return owner


def _highlight(request, highlight_id, *, own=False):
    highlight = get_object_or_404(Highlight.objects.select_related("owner"), pk=highlight_id, owner__is_active=True)
    if own:
        if highlight.owner_id != request.user.pk:
            raise PermissionDenied("Only the owner can change a highlight.")
        return highlight
    _profile_owner(request, highlight.owner.username)
    return highlight


def _detail(request, highlight):
    highlight = selectors.highlights_of(highlight.owner).get(pk=highlight.pk)  # fresh items after changes
    data = HighlightDetailSerializer(highlight, context=_context(request, highlight.owner)).data
    if highlight.owner_id != request.user.pk and not data["stories"]:
        raise NotFound("Highlight not found.")
    return data


@extend_schema(tags=["highlights"], responses=HighlightSerializer(many=True))
class UserHighlightsView(APIView):
    """The highlight circles on a profile, in order. Same privacy as the profile's posts."""

    def get(self, request, username):
        owner = _profile_owner(request, username)
        ctx = _context(request, owner)
        highlights = [
            h for h in selectors.highlights_of(owner) if owner.pk == request.user.pk or ctx["visible_items"](h)
        ]
        return Response(HighlightSerializer(highlights, many=True, context=ctx).data)


@extend_schema(tags=["highlights"])
class HighlightCreateView(APIView):
    """Make a highlight from your stories (active ones, or ones kept by your archive)."""

    @extend_schema(request=HighlightCreateSerializer, responses={201: HighlightDetailSerializer})
    def post(self, request):
        ser = HighlightCreateSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        highlight = services.create_highlight(request.user, **ser.validated_data)
        return Response(_detail(request, highlight), status=status.HTTP_201_CREATED)


@extend_schema(tags=["highlights"])
class HighlightDetailView(APIView):
    """Watch a highlight (stories you may see, in order); the owner can rename, reorder or delete it."""

    @extend_schema(responses=HighlightDetailSerializer)
    def get(self, request, highlight_id):
        return Response(_detail(request, _highlight(request, highlight_id)))

    @extend_schema(request=HighlightUpdateSerializer, responses=HighlightDetailSerializer)
    def patch(self, request, highlight_id):
        highlight = _highlight(request, highlight_id, own=True)
        ser = HighlightUpdateSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        services.update_highlight(highlight, **ser.validated_data)
        return Response(_detail(request, highlight))

    @extend_schema(responses={204: None})
    def delete(self, request, highlight_id):
        services.delete_highlight(_highlight(request, highlight_id, own=True))
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["highlights"])
class HighlightStoriesView(APIView):
    @extend_schema(request=StoryIdsSerializer, responses=HighlightDetailSerializer)
    def post(self, request, highlight_id):
        """Add stories to the end of a highlight."""
        highlight = _highlight(request, highlight_id, own=True)
        ser = StoryIdsSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        services.add_stories(highlight, ser.validated_data["story_ids"])
        return Response(_detail(request, highlight))


@extend_schema(tags=["highlights"])
class HighlightStoryDetailView(APIView):
    @extend_schema(responses={204: None})
    def delete(self, request, highlight_id, story_id):
        """Remove a story. Past 24 hours, in no other highlight and with no archive, it's then deleted."""
        services.remove_story(_highlight(request, highlight_id, own=True), story_id)
        return Response(status=status.HTTP_204_NO_CONTENT)


class NewestFirst(CursorPagination):
    ordering = ("-created_at", "-id")
    page_size = 30


@extend_schema(tags=["highlights"])
class StoryArchiveView(generics.ListAPIView):
    """Your stories past 24 hours that are still kept (in a highlight, or because Story archive is on)."""

    serializer_class = StorySerializer
    pagination_class = NewestFirst
    queryset = Story.objects.none()  # schema hint

    def get_queryset(self):
        return selectors.archived_stories(self.request.user)
