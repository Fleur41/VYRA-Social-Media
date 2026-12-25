from django.db.models import Q
from drf_spectacular.utils import OpenApiParameter, extend_schema
from rest_framework import generics, status
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.social_graph.selectors import blocked_user_ids
from common.pagination import DefaultCursorPagination

from . import selectors, services
from .models import Community, CommunityComment, CommunityPost, Membership, ModLogEntry
from .serializers import (
    BannedCommunityMemberSerializer,
    CommunityCommentSerializer,
    CommunityCommentWriteSerializer,
    CommunityMemberSerializer,
    CommunityPostSerializer,
    CommunityPostWriteSerializer,
    CommunitySerializer,
    CommunityUpdateSerializer,
    CommunityWriteSerializer,
    ModLogEntrySerializer,
    ReasonSerializer,
    RemoveMemberSerializer,
    RoleSerializer,
    TransferSerializer,
)

R, S = Membership.Role, Membership.Status
TAGS = ["communities"]


def _fresh(request, community):
    return CommunitySerializer(selectors.get_community(request.user, community.slug), context={"request": request}).data


@extend_schema(
    tags=TAGS,
    parameters=[
        OpenApiParameter("q", str, description="Search name and description"),
        OpenApiParameter("topic", str),
        OpenApiParameter("mine", bool, description="Only communities you belong to"),
    ],
)
class CommunityListCreateView(generics.ListAPIView):
    """Discover communities, or create one (you become its owner)."""

    queryset = Community.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = CommunitySerializer

    def get_throttles(self):
        self.throttle_scope = "communities" if self.request.method == "POST" else None
        return super().get_throttles()

    def get_queryset(self):
        params = self.request.query_params
        user = self.request.user
        qs = selectors.communities_for(user).exclude(
            pk__in=Membership.objects.filter(user=user, status=S.BANNED).values("community_id")
        )
        if params.get("mine") in ("1", "true"):
            qs = qs.filter(viewer_status=S.ACTIVE)
        return selectors.search(qs, params.get("q", "").strip(), params.get("topic", "").strip())

    @extend_schema(request=CommunityWriteSerializer, responses={201: CommunitySerializer})
    def post(self, request):
        ser = CommunityWriteSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        community = services.create_community(request.user, **ser.validated_data)
        return Response(_fresh(request, community), status=status.HTTP_201_CREATED)


@extend_schema(tags=TAGS)
class CommunityDetailView(APIView):
    @extend_schema(responses=CommunitySerializer)
    def get(self, request, slug):
        community = selectors.get_community(request.user, slug)
        return Response(CommunitySerializer(community, context={"request": request}).data)

    @extend_schema(request=CommunityUpdateSerializer, responses=CommunitySerializer)
    def patch(self, request, slug):
        community = selectors.get_community(request.user, slug)
        ser = CommunityUpdateSerializer(data=request.data, partial=True)
        ser.is_valid(raise_exception=True)
        services.update_community(request.user, community, **ser.validated_data)
        return Response(_fresh(request, community))

    @extend_schema(responses={204: None}, description="Owner only. Deletes every post and membership.")
    def delete(self, request, slug):
        services.delete_community(request.user, selectors.get_community(request.user, slug))
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=TAGS, request=None, responses=CommunitySerializer)
class JoinView(APIView):
    """Join a public community, or ask to join a private one (status `pending`)."""

    throttle_scope = "follows"

    def post(self, request, slug):
        community = selectors.get_community(request.user, slug)
        services.join(request.user, community)
        return Response(_fresh(request, community))


@extend_schema(tags=TAGS, request=None, responses=CommunitySerializer)
class LeaveView(APIView):
    """Leave, or withdraw a pending request. Owners must transfer ownership first."""

    def post(self, request, slug):
        community = selectors.get_community(request.user, slug)
        services.leave(request.user, community)
        return Response(_fresh(request, community))


@extend_schema(
    tags=TAGS,
    parameters=[
        OpenApiParameter("role", str, enum=[*R.values, "team"], description="`team`: everyone who runs it"),
        OpenApiParameter("q", str, description="Search username and name"),
    ],
)
class MemberListView(generics.ListAPIView):
    queryset = Membership.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = CommunityMemberSerializer

    def get_queryset(self):
        community = selectors.readable_community(self.request.user, self.kwargs["slug"])
        qs = (
            Membership.objects.filter(community=community, status=S.ACTIVE, user__is_active=True)
            .exclude(user_id__in=blocked_user_ids(self.request.user))
            .select_related("user")
        )
        role = self.request.query_params.get("role")
        if role == "team":
            qs = qs.exclude(role=R.MEMBER)
        elif role:
            qs = qs.filter(role=role)
        q = self.request.query_params.get("q", "").strip()
        return qs.filter(Q(user__username__icontains=q) | Q(user__display_name__icontains=q)) if q else qs


@extend_schema(tags=TAGS)
class JoinRequestListView(generics.ListAPIView):
    """Pending join requests (moderators and above)."""

    queryset = Membership.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = CommunityMemberSerializer

    def get_queryset(self):
        community = selectors.get_community(self.request.user, self.kwargs["slug"])
        selectors.require_rank(self.request.user, community, R.MODERATOR)
        return Membership.objects.filter(community=community, status=S.PENDING, user__is_active=True).select_related(
            "user"
        )


def _request_decision(approve):
    @extend_schema(tags=TAGS, request=None, responses={204: None})
    class _View(APIView):
        def post(self, request, slug, username):
            community = selectors.get_community(request.user, slug)
            services.decide_request(request.user, community, username, approve)
            return Response(status=status.HTTP_204_NO_CONTENT)

    _View.__name__ = "JoinRequestApproveView" if approve else "JoinRequestDeclineView"
    return _View


JoinRequestApproveView = _request_decision(True)
JoinRequestDeclineView = _request_decision(False)


@extend_schema(tags=TAGS, request=RoleSerializer, responses=CommunityMemberSerializer)
class MemberRoleView(APIView):
    """Owners can make admins and moderators; admins can make moderators."""

    def post(self, request, slug, username):
        community = selectors.get_community(request.user, slug)
        ser = RoleSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        m = services.set_role(request.user, community, username, ser.validated_data["role"])
        return Response(CommunityMemberSerializer(m, context={"request": request}).data)


@extend_schema(tags=TAGS, request=RemoveMemberSerializer, responses={204: None})
class MemberRemoveView(APIView):
    """Remove someone below your role; with `ban`, they can't rejoin until unbanned."""

    def post(self, request, slug, username):
        community = selectors.get_community(request.user, slug)
        ser = RemoveMemberSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        services.remove_member(request.user, community, username, **ser.validated_data)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=TAGS)
class BanListView(generics.ListAPIView):
    queryset = Membership.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = BannedCommunityMemberSerializer

    def get_queryset(self):
        community = selectors.get_community(self.request.user, self.kwargs["slug"])
        selectors.require_rank(self.request.user, community, R.MODERATOR)
        return Membership.objects.filter(community=community, status=S.BANNED).select_related("user")


@extend_schema(tags=TAGS, responses={204: None})
class UnbanView(APIView):
    def delete(self, request, slug, username):
        services.unban(request.user, selectors.get_community(request.user, slug), username)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=TAGS, request=TransferSerializer, responses=CommunitySerializer)
class TransferOwnershipView(APIView):
    """Hand the community to another member. You stay on as an admin."""

    def post(self, request, slug):
        community = selectors.get_community(request.user, slug)
        ser = TransferSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        services.transfer_ownership(request.user, community, ser.validated_data["username"])
        return Response(_fresh(request, community))


@extend_schema(tags=TAGS)
class ModLogView(generics.ListAPIView):
    queryset = ModLogEntry.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = ModLogEntrySerializer

    def get_queryset(self):
        community = selectors.get_community(self.request.user, self.kwargs["slug"])
        selectors.require_rank(self.request.user, community, R.MODERATOR)
        return community.mod_log.select_related("actor", "target_user")


# --- posts ---------------------------------------------------------------------


@extend_schema(
    tags=TAGS,
    parameters=[
        OpenApiParameter("include_removed", bool, description="Moderators: also list removed posts"),
        OpenApiParameter("removed", bool, description="Moderators: only removed posts"),
    ],
)
class CommunityPostListCreateView(generics.ListAPIView):
    queryset = CommunityPost.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = CommunityPostSerializer

    def get_throttles(self):
        self.throttle_scope = "community_posts" if self.request.method == "POST" else None
        return super().get_throttles()

    def get_queryset(self):
        community = selectors.readable_community(self.request.user, self.kwargs["slug"])
        only_removed = self.request.query_params.get("removed") in ("1", "true")
        include_removed = only_removed or self.request.query_params.get("include_removed") in ("1", "true")
        if include_removed:
            selectors.require_rank(self.request.user, community, R.MODERATOR)
        posts = selectors.posts_in(self.request.user, community, include_removed).select_related("community")
        return posts.filter(removed_at__isnull=False) if only_removed else posts

    @extend_schema(request=CommunityPostWriteSerializer, responses={201: CommunityPostSerializer})
    def post(self, request, slug):
        community = selectors.get_community(request.user, slug)
        ser = CommunityPostWriteSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        post = services.create_post(request.user, community, **ser.validated_data)
        return Response(CommunityPostSerializer(post, context={"request": request}).data, status=201)


@extend_schema(tags=TAGS, responses=CommunityPostSerializer(many=True))
class PinnedPostsView(APIView):
    """Pinned posts (at most 3), shown above the feed."""

    def get(self, request, slug):
        community = selectors.readable_community(request.user, slug)
        posts = selectors.posts_in(request.user, community).filter(is_pinned=True).select_related("community")
        return Response(CommunityPostSerializer(posts.order_by("-created_at"), many=True).data)


@extend_schema(tags=TAGS)
class CommunityPostDetailView(APIView):
    @extend_schema(responses=CommunityPostSerializer)
    def get(self, request, post_id):
        return Response(CommunityPostSerializer(selectors.get_post(request.user, post_id)).data)

    @extend_schema(request=CommunityPostWriteSerializer, responses=CommunityPostSerializer)
    def patch(self, request, post_id):
        post = selectors.get_post(request.user, post_id)
        ser = CommunityPostWriteSerializer(data=request.data, partial=True)
        ser.is_valid(raise_exception=True)
        return Response(CommunityPostSerializer(services.update_post(request.user, post, **ser.validated_data)).data)

    @extend_schema(responses={204: None})
    def delete(self, request, post_id):
        services.delete_post(request.user, selectors.get_post(request.user, post_id))
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=TAGS, request=ReasonSerializer, responses=CommunityPostSerializer)
class CommunityPostRemoveView(APIView):
    """Moderators: hide a post from the community. It stays in the mod log and can be restored."""

    def post(self, request, post_id):
        post = selectors.get_post(request.user, post_id, include_removed=True)
        ser = ReasonSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        return Response(CommunityPostSerializer(services.remove_post(request.user, post, **ser.validated_data)).data)


@extend_schema(tags=TAGS, request=None, responses=CommunityPostSerializer)
class CommunityPostRestoreView(APIView):
    def post(self, request, post_id):
        post = selectors.get_post(request.user, post_id, include_removed=True)
        return Response(CommunityPostSerializer(services.restore_post(request.user, post)).data)


@extend_schema(tags=TAGS)
class CommunityPostPinView(APIView):
    @extend_schema(request=None, responses=CommunityPostSerializer)
    def post(self, request, post_id):
        post = selectors.get_post(request.user, post_id)
        return Response(CommunityPostSerializer(services.set_pinned(request.user, post, True)).data)

    @extend_schema(responses=CommunityPostSerializer)
    def delete(self, request, post_id):
        post = selectors.get_post(request.user, post_id)
        return Response(CommunityPostSerializer(services.set_pinned(request.user, post, False)).data)


# --- comments ------------------------------------------------------------------


class OldestFirstPagination(DefaultCursorPagination):
    ordering = ("created_at", "id")


@extend_schema(tags=TAGS)
class CommunityCommentListCreateView(generics.ListAPIView):
    """Comments, oldest first."""

    queryset = CommunityComment.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = CommunityCommentSerializer
    pagination_class = OldestFirstPagination

    def get_throttles(self):
        self.throttle_scope = "comments" if self.request.method == "POST" else None
        return super().get_throttles()

    def get_queryset(self):
        return selectors.comments_on(self.request.user, selectors.get_post(self.request.user, self.kwargs["post_id"]))

    @extend_schema(request=CommunityCommentWriteSerializer, responses={201: CommunityCommentSerializer})
    def post(self, request, post_id):
        post = selectors.get_post(request.user, post_id)
        ser = CommunityCommentWriteSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        comment = services.add_comment(request.user, post, ser.validated_data["body"])
        return Response(CommunityCommentSerializer(comment, context={"request": request}).data, status=201)


@extend_schema(tags=TAGS, responses={204: None})
class CommunityCommentDetailView(APIView):
    def delete(self, request, comment_id):
        services.delete_comment(request.user, selectors.get_comment(request.user, comment_id))
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=TAGS, request=ReasonSerializer, responses={204: None})
class CommunityCommentRemoveView(APIView):
    def post(self, request, comment_id):
        comment = selectors.get_comment(request.user, comment_id)
        ser = ReasonSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        services.remove_comment(request.user, comment, **ser.validated_data)
        return Response(status=status.HTTP_204_NO_CONTENT)
