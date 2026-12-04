from django.urls import path

from . import views

# Mounted under /api/v1/users/<username>/
user_urlpatterns = [
    path("follow/", views.FollowView.as_view(), name="user-follow"),
    path("followers/", views.FollowersListView.as_view(), name="user-followers"),
    path("following/", views.FollowingListView.as_view(), name="user-following"),
    path("block/", views.BlockView.as_view(), name="user-block"),
    path("mute/", views.MuteView.as_view(), name="user-mute"),
    path("restrict/", views.RestrictView.as_view(), name="user-restrict"),
    path("close-friend/", views.CloseFriendView.as_view(), name="user-close-friend"),
    path("hide-story/", views.StoryHideView.as_view(), name="user-hide-story"),
]

# Mounted under /api/v1/me/
me_urlpatterns = [
    path("follow-requests/", views.FollowRequestListView.as_view(), name="follow-requests"),
    path(
        "follow-requests/<str:username>/accept/", views.FollowRequestAcceptView.as_view(), name="follow-request-accept"
    ),
    path(
        "follow-requests/<str:username>/reject/", views.FollowRequestRejectView.as_view(), name="follow-request-reject"
    ),
    path("followers/<str:username>/", views.RemoveFollowerView.as_view(), name="remove-follower"),
    path("blocked/", views.BlockedListView.as_view(), name="blocked-list"),
    path("muted/", views.MutedListView.as_view(), name="muted-list"),
    path("restricted/", views.RestrictedListView.as_view(), name="restricted-list"),
    path("close-friends/", views.CloseFriendsListView.as_view(), name="close-friends-list"),
    path("story-hidden/", views.StoryHiddenListView.as_view(), name="story-hidden-list"),
]
