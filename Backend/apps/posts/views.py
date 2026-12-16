from django.contrib.auth import get_user_model
from django.db.models import Q
from django.shortcuts import get_object_or_404
from drf_spectacular.utils import OpenApiParameter, extend_schema, inline_serializer
from rest_framework import generics, serializers, status
from rest_framework.exceptions import NotFound, PermissionDenied
from rest_framework.parsers import FormParser, MultiPartParser
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.social_graph.selectors import can_view_profile_content, has_blocked

from . import services
from .models import Post, PostMedia
from .selectors import POST_PREFETCH, feed_for, visible_posts_for, with_viewer_state
from .serializers import (
    MediaAltTextSerializer,
    MediaSerializer,
    MediaUploadSerializer,
    PostCreateSerializer,
    PostSerializer,
    PostUpdateSerializer,
    RepostSerializer,
)

User = get_user_model()


def get_post_for_viewer(request, post_id, *, include_own_archived=True):
    """Fetch a post the requester may see, or 404 (never reveal private posts)."""
    viewer = request.user
    qs = visible_posts_for(viewer)
    if include_own_archived:
        own = Post.objects.filter(author=viewer, pk=post_id, removed_at__isnull=True)
        post = with_viewer_state(qs.filter(pk=post_id), viewer).first() or with_viewer_state(own, viewer).first()
    else:
        post = with_viewer_state(qs.filter(pk=post_id), viewer).first()
    if post is None:
        raise NotFound("Post not found.")
    return post


def _feed_parameters():
    from apps.recommendations.views import ORDER, PAGE, REFRESH

    return [ORDER, REFRESH, PAGE]


class _PostList(generics.ListAPIView):
    queryset = Post.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = PostSerializer

    def base_queryset(self):
        raise NotImplementedError

    def get_queryset(self):
        return with_viewer_state(self.base_queryset(), self.request.user)


@extend_schema(tags=["posts"])
class MediaUploadView(APIView):
    """Step 1 of creating a post: upload an image/video, get a media id."""

    parser_classes = [MultiPartParser, FormParser]
    throttle_scope = "uploads"

    @extend_schema(request={"multipart/form-data": MediaUploadSerializer}, responses={201: MediaSerializer})
    def post(self, request):
        ser = MediaUploadSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        media = services.upload_media(owner=request.user, **ser.validated_data)
        return Response(MediaSerializer(media, context={"request": request}).data, status=status.HTTP_201_CREATED)


@extend_schema(tags=["posts"])
class MediaDetailView(APIView):
    """Poll an upload's processing status (videos), describe it, or discard an unattached upload."""

    @extend_schema(responses=MediaSerializer)
    def get(self, request, media_id):
        media = get_object_or_404(PostMedia, pk=media_id, owner=request.user)
        return Response(MediaSerializer(media, context={"request": request}).data)

    @extend_schema(request=MediaAltTextSerializer, responses=MediaSerializer)
    def patch(self, request, media_id):
        """Change the description read out by screen readers, before or after posting."""
        media = get_object_or_404(PostMedia, pk=media_id, owner=request.user)
        ser = MediaAltTextSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        media.alt_text = ser.validated_data["alt_text"].strip()
        media.save(update_fields=["alt_text"])
        return Response(MediaSerializer(media, context={"request": request}).data)

    @extend_schema(responses={204: None})
    def delete(self, request, media_id):
        media = get_object_or_404(PostMedia, pk=media_id, owner=request.user, post__isnull=True)
        media.delete()
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["posts"])
class PostCreateView(APIView):
    """Step 2: create the post with caption + uploaded media ids."""

    @extend_schema(request=PostCreateSerializer, responses={201: PostSerializer})
    def post(self, request):
        ser = PostCreateSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        post = services.create_post(author=request.user, **ser.validated_data)
        post = get_post_for_viewer(request, post.pk)
        return Response(PostSerializer(post, context={"request": request}).data, status=status.HTTP_201_CREATED)


@extend_schema(tags=["posts"])
class PostDetailView(APIView):
    @extend_schema(responses=PostSerializer)
    def get(self, request, post_id):
        post = get_post_for_viewer(request, post_id)
        return Response(PostSerializer(post, context={"request": request}).data)

    @extend_schema(request=PostUpdateSerializer, responses=PostSerializer)
    def patch(self, request, post_id):
        post = get_post_for_viewer(request, post_id)
        if post.author_id != request.user.pk:
            raise PermissionDenied("You can only edit your own posts.")
        ser = PostUpdateSerializer(post, data=request.data, partial=True)
        ser.is_valid(raise_exception=True)
        services.update_post(post, **ser.validated_data)
        post = get_post_for_viewer(request, post_id)
        return Response(PostSerializer(post, context={"request": request}).data)

    @extend_schema(responses={204: None})
    def delete(self, request, post_id):
        post = get_post_for_viewer(request, post_id)
        if post.author_id != request.user.pk:
            raise PermissionDenied("You can only delete your own posts.")
        services.delete_post(post)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["posts"], request=RepostSerializer, responses={201: PostSerializer})
class RepostView(APIView):
    def post(self, request, post_id):
        original = get_post_for_viewer(request, post_id, include_own_archived=False)
        ser = RepostSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        post = services.repost(user=request.user, original=original, **ser.validated_data)
        post = get_post_for_viewer(request, post.pk)
        return Response(PostSerializer(post, context={"request": request}).data, status=status.HTTP_201_CREATED)

    @extend_schema(responses={200: inline_serializer("RepostState", {"repost_count": serializers.IntegerField()})})
    def delete(self, request, post_id):
        """Undo your repost. Also works once the original is hidden from you; no repost is fine too."""
        post = get_object_or_404(Post, pk=post_id)
        return Response({"repost_count": services.undo_repost(user=request.user, post=post)})


@extend_schema(tags=["feed"])
class FeedView(_PostList):
    """
    Home: you + people you follow. Ranked by default (relevance + recency + diversity, each
    post with a `reason`), or newest first with ?order=latest or the home_feed_order setting.
    """

    def get_serializer_class(self):
        from apps.recommendations.serializers import RankedPostSerializer

        return RankedPostSerializer

    def base_queryset(self):
        return feed_for(self.request.user)

    def order(self):
        requested = self.request.query_params.get("order")
        if requested in ("ranked", "latest"):
            return requested
        return getattr(getattr(self.request.user, "settings", None), "home_feed_order", "ranked")

    @extend_schema(parameters=_feed_parameters())
    def get(self, request, *args, **kwargs):
        return super().get(request, *args, **kwargs)

    def list(self, request, *args, **kwargs):
        if self.order() == "latest":
            return super().list(request, *args, **kwargs)
        from apps.recommendations.feeds import ranked_home
        from apps.recommendations.views import ranked_response, wants_refresh

        return ranked_response(self, request, ranked_home(request.user, refresh=wants_refresh(request)))


@extend_schema(
    tags=["posts"],
    parameters=[
        OpenApiParameter("kind", str, enum=["post", "reel"], description="Only posts or only reels; default all")
    ],
)
class UserPostsView(_PostList):
    """A user's posts (grid on the profile). Private accounts: followers only."""

    def base_queryset(self):
        owner = get_object_or_404(User, username__iexact=self.kwargs["username"], is_active=True)
        if has_blocked(owner, self.request.user):
            raise NotFound("User not found.")
        if not can_view_profile_content(self.request.user, owner):
            raise PermissionDenied("This account is private.")
        posts = visible_posts_for(self.request.user).filter(author=owner)
        kind = self.request.query_params.get("kind")
        # The profile's Reels tab; an unknown kind is ignored rather than refused, like other list filters.
        return posts.filter(kind=kind) if kind in Post.Kind.values else posts


@extend_schema(tags=["posts"])
class ArchiveView(_PostList):
    """My archived posts (only visible to me)."""

    def base_queryset(self):
        return (
            Post.objects.filter(author=self.request.user, is_archived=True, removed_at__isnull=True)
            .select_related("author", "repost_of", "repost_of__author")
            .prefetch_related(*POST_PREFETCH)
        )


@extend_schema(tags=["posts"])
class HashtagPostsView(_PostList):
    def base_queryset(self):
        name = self.kwargs["name"].lstrip("#").lower()
        return visible_posts_for(self.request.user).filter(Q(hashtags__name=name)).distinct()
