from django.db.models import Count, Exists, F, OuterRef, Q, Subquery
from django.db.models.functions import Coalesce
from django.shortcuts import get_object_or_404
from drf_spectacular.utils import extend_schema
from rest_framework import generics, status
from rest_framework.exceptions import NotFound, PermissionDenied
from rest_framework.pagination import CursorPagination
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.posts.models import Post
from apps.posts.selectors import get_visible_post_or_none, visible_posts_for, with_viewer_state
from apps.posts.serializers import PostSerializer
from apps.posts.views import get_post_for_viewer
from apps.social_graph.selectors import blocked_user_ids

from . import services
from .models import Comment, CommentLike, Like
from .serializers import (
    CommentCreateSerializer,
    CommentSerializer,
    CommentUpdateSerializer,
    LikerSerializer,
    LikeStateSerializer,
)


class OldestFirstPagination(CursorPagination):
    ordering = ("created_at", "id")
    page_size = 20
    page_size_query_param = "page_size"
    max_page_size = 50


class SavedAtPagination(CursorPagination):
    ordering = ("-saved_at", "-id")
    page_size = 20
    page_size_query_param = "page_size"
    max_page_size = 50


def _like_state(post_id, liked):
    return {"liked": liked, "like_count": Post.objects.values_list("like_count", flat=True).get(pk=post_id)}


@extend_schema(tags=["interactions"])
class LikeView(APIView):
    """Idempotent like/unlike — safe for optimistic UI with retries."""

    @extend_schema(request=None, responses=LikeStateSerializer)
    def post(self, request, post_id):
        post = get_post_for_viewer(request, post_id)
        services.like(request.user, post)
        return Response(_like_state(post.pk, True))

    @extend_schema(responses=LikeStateSerializer)
    def delete(self, request, post_id):
        post = get_post_for_viewer(request, post_id)
        services.unlike(request.user, post)
        return Response(_like_state(post.pk, False))


@extend_schema(tags=["interactions"])
class LikersView(generics.ListAPIView):
    queryset = Like.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = LikerSerializer

    def get_queryset(self):
        post = get_post_for_viewer(self.request, self.kwargs["post_id"])
        return (
            Like.objects.filter(post=post, user__is_active=True)
            .exclude(user_id__in=blocked_user_ids(self.request.user))
            .select_related("user")
        )


def _comments_qs(request):
    viewer = request.user
    visible = (
        Comment.objects.filter(author__is_active=True, removed_at__isnull=True)
        # Restricted comments: only their author and the post's author see them.
        .filter(Q(restricted=False) | Q(author=viewer) | Q(post__author=viewer))
        .exclude(author_id__in=blocked_user_ids(viewer))
    )
    # Replies that reply_count leaves out but this viewer does see.
    hidden = visible.filter(parent=OuterRef("pk"), restricted=True).order_by().values("parent").annotate(n=Count("pk"))
    return (
        visible.annotate(hidden_replies=Coalesce(Subquery(hidden.values("n")), 0))
        .select_related("author", "post")
        .prefetch_related("mentions__user")
        .annotate(viewer_has_liked=Exists(CommentLike.objects.filter(comment=OuterRef("pk"), user=viewer)))
    )


@extend_schema(tags=["interactions"])
class CommentListCreateView(generics.ListAPIView):
    """Top-level comments (oldest first) and creating comments/replies."""

    queryset = Comment.objects.none()  # schema hint; real queryset in get_queryset()

    serializer_class = CommentSerializer
    pagination_class = OldestFirstPagination

    def get_throttles(self):
        self.throttle_scope = "comments" if self.request.method == "POST" else None
        return super().get_throttles()

    def get_queryset(self):
        post = get_post_for_viewer(self.request, self.kwargs["post_id"])
        return _comments_qs(self.request).filter(post=post, parent__isnull=True)

    @extend_schema(request=CommentCreateSerializer, responses={201: CommentSerializer})
    def post(self, request, post_id):
        post = get_post_for_viewer(request, post_id)
        ser = CommentCreateSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        parent = None
        if ser.validated_data.get("parent_id"):
            parent = _comments_qs(request).filter(pk=ser.validated_data["parent_id"], post=post).first()
            if parent is None:
                raise NotFound("Comment not found.")
        comment = services.add_comment(user=request.user, post=post, body=ser.validated_data["body"], parent=parent)
        return Response(CommentSerializer(comment, context={"request": request}).data, status=status.HTTP_201_CREATED)


def _get_comment_for_viewer(request, comment_id):
    comment = get_object_or_404(_comments_qs(request), pk=comment_id)
    if not get_visible_post_or_none(request.user, comment.post_id) and comment.post.author_id != request.user.pk:
        raise NotFound("Comment not found.")
    return comment


@extend_schema(tags=["interactions"])
class CommentRepliesView(generics.ListAPIView):
    queryset = Comment.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = CommentSerializer
    pagination_class = OldestFirstPagination

    def get_queryset(self):
        parent = _get_comment_for_viewer(self.request, self.kwargs["comment_id"])
        return _comments_qs(self.request).filter(parent=parent)


@extend_schema(tags=["interactions"])
class CommentApproveView(APIView):
    """Post author: show a comment from someone you restricted to everyone."""

    @extend_schema(request=None, responses=CommentSerializer)
    def post(self, request, comment_id):
        comment = _get_comment_for_viewer(request, comment_id)
        if comment.post.author_id != request.user.pk:
            raise PermissionDenied("Only the post's author can approve comments.")
        services.approve_comment(comment)
        return Response(CommentSerializer(comment, context={"request": request}).data)


@extend_schema(tags=["interactions"])
class CommentLikeView(APIView):
    """Like or unlike a comment. Idempotent, so the app can show it at once and retry."""

    @extend_schema(request=None, responses=LikeStateSerializer)
    def post(self, request, comment_id):
        comment = _get_comment_for_viewer(request, comment_id)
        services.like_comment(request.user, comment)
        return Response(_comment_like_state(comment.pk, True))

    @extend_schema(responses=LikeStateSerializer)
    def delete(self, request, comment_id):
        comment = _get_comment_for_viewer(request, comment_id)
        services.unlike_comment(request.user, comment)
        return Response(_comment_like_state(comment.pk, False))


def _comment_like_state(comment_id, liked):
    return {"liked": liked, "like_count": Comment.objects.values_list("like_count", flat=True).get(pk=comment_id)}


@extend_schema(tags=["interactions"])
class CommentDetailView(APIView):
    @extend_schema(request=CommentUpdateSerializer, responses=CommentSerializer)
    def patch(self, request, comment_id):
        comment = _get_comment_for_viewer(request, comment_id)
        if comment.author_id != request.user.pk:
            raise PermissionDenied("You can only edit your own comments.")
        ser = CommentUpdateSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        services.edit_comment(comment, ser.validated_data["body"])
        return Response(CommentSerializer(comment, context={"request": request}).data)

    @extend_schema(responses={204: None})
    def delete(self, request, comment_id):
        comment = _get_comment_for_viewer(request, comment_id)
        if request.user.pk not in (comment.author_id, comment.post.author_id):
            raise PermissionDenied("You can't delete this comment.")
        services.delete_comment(comment)
        return Response(status=status.HTTP_204_NO_CONTENT)


class _PostToggleView(APIView):
    add = remove = None

    @extend_schema(request=None, responses={204: None})
    def post(self, request, post_id):
        type(self).add(request.user, get_post_for_viewer(request, post_id))
        return Response(status=status.HTTP_204_NO_CONTENT)

    @extend_schema(responses={204: None})
    def delete(self, request, post_id):
        post = Post.objects.filter(pk=post_id).first()
        if post:
            type(self).remove(request.user, post)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["interactions"])
class SaveView(_PostToggleView):
    add, remove = staticmethod(services.save_post), staticmethod(services.unsave_post)


@extend_schema(tags=["interactions"])
class HideView(_PostToggleView):
    """'Not interested' — hide from my feed."""

    add, remove = staticmethod(services.hide_post), staticmethod(services.unhide_post)


@extend_schema(tags=["interactions"])
class SavedPostsView(generics.ListAPIView):
    """My saved posts, most recently saved first. Posts I can no longer see are omitted."""

    queryset = Post.objects.none()  # schema hint; real queryset in get_queryset()

    serializer_class = PostSerializer
    pagination_class = SavedAtPagination

    def get_queryset(self):
        saved = visible_posts_for(self.request.user).filter(bookmarks__user=self.request.user)
        return with_viewer_state(saved.annotate(saved_at=F("bookmarks__created_at")), self.request.user)
