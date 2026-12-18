from django.db.models import Q
from django.shortcuts import get_object_or_404
from drf_spectacular.utils import OpenApiParameter, extend_schema
from rest_framework import generics, status
from rest_framework.exceptions import NotFound, PermissionDenied
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.accounts.models import User
from apps.accounts.serializers import UserSummarySerializer
from apps.notifications.page_details import post_thumbnails
from apps.posts.views import _PostList, get_post_for_viewer
from apps.social_graph.selectors import can_view_profile_content, has_blocked

from . import selectors, services
from .models import PostTag
from .serializers import PendingTagSerializer, PostTagDetailSerializer, SetTagsSerializer


@extend_schema(tags=["tagging"])
class PostTagsView(APIView):
    """
    People tagged in a post. Everyone who can see the post sees approved tags; the author
    and the tagged person also see pending ones. PUT (author only) replaces the whole list.
    """

    def _tags(self, request, post):
        qs = PostTag.objects.filter(post=post, user__is_active=True).exclude(status=PostTag.Status.REMOVED)
        if request.user.pk != post.author_id:
            qs = qs.filter(Q(status=PostTag.Status.APPROVED) | Q(user=request.user))
        from apps.social_graph.selectors import blocked_user_ids

        qs = qs.exclude(user_id__in=blocked_user_ids(request.user))
        return PostTagDetailSerializer(qs.select_related("user"), many=True, context={"request": request}).data

    @extend_schema(responses=PostTagDetailSerializer(many=True))
    def get(self, request, post_id):
        return Response(self._tags(request, get_post_for_viewer(request, post_id)))

    @extend_schema(request=SetTagsSerializer, responses=PostTagDetailSerializer(many=True))
    def put(self, request, post_id):
        post = get_post_for_viewer(request, post_id)
        if post.author_id != request.user.pk:
            raise PermissionDenied("Only the author can tag people in a post.")
        ser = SetTagsSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        services.set_tags(post, request.user, ser.validated_data["tags"])
        return Response(self._tags(request, post))


def _my_tag(request, post_id):
    post = get_post_for_viewer(request, post_id)
    tag = PostTag.objects.filter(post=post, user=request.user).exclude(status=PostTag.Status.REMOVED).first()
    if tag is None:
        raise NotFound("You aren't tagged in this post.")
    return tag


@extend_schema(tags=["tagging"])
class MyTagView(APIView):
    """Remove yourself from a post's tags. The author can't tag you on that post again."""

    @extend_schema(request=None, responses={204: None})
    def delete(self, request, post_id):
        services.remove_self(_my_tag(request, post_id))
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["tagging"])
class ApproveTagView(APIView):
    """Approve a pending tag (when 'Review tags' is on) so it shows on the post and your Tagged tab."""

    @extend_schema(request=None, responses=PostTagDetailSerializer)
    def post(self, request, post_id):
        tag = services.approve_tag(_my_tag(request, post_id))
        return Response(PostTagDetailSerializer(tag, context={"request": request}).data)


@extend_schema(tags=["tagging"])
class PendingTagsView(generics.ListAPIView):
    """Tags waiting for your approval."""

    serializer_class = PendingTagSerializer
    queryset = PostTag.objects.none()  # schema hint

    def get_queryset(self):
        return selectors.pending_tags_for(self.request.user)

    def paginate_queryset(self, queryset):
        self._page = super().paginate_queryset(queryset)
        return self._page

    def get_serializer_context(self):
        context = super().get_serializer_context()
        page = getattr(self, "_page", None)
        if page is not None:
            context["thumbnails"] = post_thumbnails(self.request.user, {tag.post_id for tag in page})
        return context


@extend_schema(tags=["tagging"])
class TaggedPostsView(_PostList):
    """A profile's Tagged tab: posts the person approved being tagged in that you can see."""

    def base_queryset(self):
        owner = get_object_or_404(User, username__iexact=self.kwargs["username"], is_active=True)
        if has_blocked(owner, self.request.user):
            raise NotFound("User not found.")
        if not can_view_profile_content(self.request.user, owner):
            raise PermissionDenied("This account is private.")
        return selectors.tagged_posts(self.request.user, owner)


@extend_schema(
    tags=["tagging"],
    parameters=[
        OpenApiParameter("q", str, description="Start of a username or display name"),
        OpenApiParameter("for", str, enum=["mention", "tag"], description="Default mention"),
    ],
    responses=UserSummarySerializer(many=True),
)
class MentionSuggestView(APIView):
    """Autocomplete for '@' and 'Tag people': only accounts that accept it from you, people you follow first."""

    throttle_scope = "search"

    def get(self, request):
        field = "allow_tags_from" if request.query_params.get("for") == "tag" else "allow_mentions_from"
        users = selectors.mentionable_users(request.user, request.query_params.get("q"), field)
        return Response(UserSummarySerializer(users, many=True, context={"request": request}).data)
