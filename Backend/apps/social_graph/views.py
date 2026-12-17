from django.contrib.auth import get_user_model
from django.shortcuts import get_object_or_404
from drf_spectacular.utils import extend_schema
from rest_framework import generics, status
from rest_framework.exceptions import NotFound, PermissionDenied
from rest_framework.response import Response
from rest_framework.views import APIView

from . import selectors, services
from .models import Block, CloseFriend, Follow, Mute, Restrict, StoryHide
from .serializers import FollowStatusSerializer, edge_serializer, profile_edge_serializer

User = get_user_model()

FollowerEdgeSerializer = edge_serializer("follower")
ProfileFollowerEdgeSerializer = profile_edge_serializer("follower")
ProfileFollowingEdgeSerializer = profile_edge_serializer("following")
BlockedEdgeSerializer = edge_serializer("blocked")
MutedEdgeSerializer = edge_serializer("muted")
RestrictedEdgeSerializer = edge_serializer("restricted")
FriendEdgeSerializer = edge_serializer("friend")
HiddenEdgeSerializer = edge_serializer("hidden")


def _target(request, username, *, allow_blocked_by_me=False):
    """Resolve a username, hiding users who blocked the requester."""
    user = get_object_or_404(User, username__iexact=username, is_active=True)
    if selectors.has_blocked(user, request.user):
        raise NotFound("User not found.")
    if not allow_blocked_by_me and selectors.has_blocked(request.user, user):
        raise PermissionDenied("Unblock this account first.")
    return user


@extend_schema(tags=["social graph"])
class FollowView(APIView):
    throttle_scope = "follows"

    @extend_schema(request=None, responses=FollowStatusSerializer)
    def post(self, request, username):
        """Follow (or request to follow a private account)."""
        target = _target(request, username)
        services.follow(request.user, target)
        return Response({"follow_status": selectors.follow_status(request.user, target)})

    @extend_schema(responses=FollowStatusSerializer)
    def delete(self, request, username):
        """Unfollow or cancel a pending request."""
        target = _target(request, username, allow_blocked_by_me=True)
        services.unfollow(request.user, target)
        return Response({"follow_status": "none"})


class _ProfileEdgeList(generics.ListAPIView):
    """Followers/following of a user — only if the viewer may see their content."""

    #: The edge's side that is listed: "follower" or "following".
    listed = None

    def paginate_queryset(self, queryset):
        page = super().paginate_queryset(queryset)
        edges = page if page is not None else queryset
        # One query for the whole page, for the Follow buttons next to each person.
        self.follow_statuses = selectors.follow_statuses(
            self.request.user, [getattr(edge, f"{self.listed}_id") for edge in edges]
        )
        return page

    def get_serializer_context(self):
        return {**super().get_serializer_context(), "follow_statuses": getattr(self, "follow_statuses", {})}

    def get_owner(self):
        owner = _target(self.request, self.kwargs["username"], allow_blocked_by_me=True)
        if not selectors.can_view_profile_content(self.request.user, owner):
            raise PermissionDenied("This account is private.")
        return owner


@extend_schema(tags=["social graph"])
class FollowersListView(_ProfileEdgeList):
    queryset = Follow.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = ProfileFollowerEdgeSerializer
    listed = "follower"

    def get_queryset(self):
        owner = self.get_owner()
        return (
            Follow.objects.filter(following=owner, status=Follow.Status.ACCEPTED, follower__is_active=True)
            .exclude(follower_id__in=selectors.blocked_user_ids(self.request.user))
            .select_related("follower")
        )


@extend_schema(tags=["social graph"])
class FollowingListView(_ProfileEdgeList):
    queryset = Follow.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = ProfileFollowingEdgeSerializer
    listed = "following"

    def get_queryset(self):
        owner = self.get_owner()
        return (
            Follow.objects.filter(follower=owner, status=Follow.Status.ACCEPTED, following__is_active=True)
            .exclude(following_id__in=selectors.blocked_user_ids(self.request.user))
            .select_related("following")
        )


@extend_schema(tags=["social graph"])
class FollowRequestListView(generics.ListAPIView):
    """Incoming follow requests for my (private) account."""

    queryset = Follow.objects.none()  # schema hint; real queryset in get_queryset()

    serializer_class = FollowerEdgeSerializer

    def get_queryset(self):
        return Follow.objects.filter(following=self.request.user, status=Follow.Status.PENDING).select_related(
            "follower"
        )


@extend_schema(tags=["social graph"], request=None, responses={204: None})
class FollowRequestAcceptView(APIView):
    def post(self, request, username):
        services.accept_request(request.user, _target(request, username))
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["social graph"], request=None, responses={204: None})
class FollowRequestRejectView(APIView):
    def post(self, request, username):
        requester = get_object_or_404(User, username__iexact=username)
        services.reject_request(request.user, requester)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["social graph"], responses={204: None})
class RemoveFollowerView(APIView):
    def delete(self, request, username):
        follower = get_object_or_404(User, username__iexact=username)
        services.remove_follower(request.user, follower)
        return Response(status=status.HTTP_204_NO_CONTENT)


class _ToggleView(APIView):
    """POST adds the relation, DELETE removes it. Both idempotent."""

    add = remove = None
    allow_blocked_by_me = True

    @extend_schema(request=None, responses={204: None})
    def post(self, request, username):
        type(self).add(request.user, _target(request, username, allow_blocked_by_me=self.allow_blocked_by_me))
        return Response(status=status.HTTP_204_NO_CONTENT)

    @extend_schema(responses={204: None})
    def delete(self, request, username):
        type(self).remove(request.user, get_object_or_404(User, username__iexact=username))
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["social graph"])
class BlockView(_ToggleView):
    add, remove = staticmethod(services.block), staticmethod(services.unblock)


@extend_schema(tags=["social graph"])
class MuteView(_ToggleView):
    add, remove = staticmethod(services.mute), staticmethod(services.unmute)


@extend_schema(tags=["social graph"])
class RestrictView(_ToggleView):
    """Restrict quietly: they aren't told (see apps.social_graph.models.Restrict for what it does)."""

    add, remove = staticmethod(services.restrict), staticmethod(services.unrestrict)


@extend_schema(tags=["social graph"])
class StoryHideView(_ToggleView):
    """Hide your stories and highlights from this person. They aren't told."""

    add, remove = staticmethod(services.hide_story_from), staticmethod(services.unhide_story_from)


@extend_schema(tags=["social graph"])
class StoryHiddenListView(generics.ListAPIView):
    queryset = StoryHide.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = HiddenEdgeSerializer

    def get_queryset(self):
        return StoryHide.objects.filter(owner=self.request.user).select_related("hidden")


@extend_schema(tags=["social graph"])
class CloseFriendView(_ToggleView):
    add, remove = staticmethod(services.add_close_friend), staticmethod(services.remove_close_friend)
    allow_blocked_by_me = False


@extend_schema(tags=["social graph"])
class BlockedListView(generics.ListAPIView):
    queryset = Block.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = BlockedEdgeSerializer

    def get_queryset(self):
        return Block.objects.filter(blocker=self.request.user).select_related("blocked")


@extend_schema(tags=["social graph"])
class MutedListView(generics.ListAPIView):
    queryset = Mute.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = MutedEdgeSerializer

    def get_queryset(self):
        return Mute.objects.filter(muter=self.request.user).select_related("muted")


@extend_schema(tags=["social graph"])
class RestrictedListView(generics.ListAPIView):
    queryset = Restrict.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = RestrictedEdgeSerializer

    def get_queryset(self):
        return Restrict.objects.filter(restrictor=self.request.user).select_related("restricted")


@extend_schema(tags=["social graph"])
class CloseFriendsListView(generics.ListAPIView):
    queryset = CloseFriend.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = FriendEdgeSerializer

    def get_queryset(self):
        return CloseFriend.objects.filter(owner=self.request.user).select_related("friend")
