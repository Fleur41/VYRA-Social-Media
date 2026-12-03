from django.urls import path

from . import views

c = "communities/<slug:slug>/"
urlpatterns = [
    path("communities/", views.CommunityListCreateView.as_view(), name="communities"),
    path(c, views.CommunityDetailView.as_view(), name="community-detail"),
    path(c + "join/", views.JoinView.as_view(), name="community-join"),
    path(c + "leave/", views.LeaveView.as_view(), name="community-leave"),
    path(c + "members/", views.MemberListView.as_view(), name="community-members"),
    path(c + "members/<str:username>/role/", views.MemberRoleView.as_view(), name="community-member-role"),
    path(c + "members/<str:username>/remove/", views.MemberRemoveView.as_view(), name="community-member-remove"),
    path(c + "requests/", views.JoinRequestListView.as_view(), name="community-requests"),
    path(c + "requests/<str:username>/approve/", views.JoinRequestApproveView.as_view(), name="community-approve"),
    path(c + "requests/<str:username>/decline/", views.JoinRequestDeclineView.as_view(), name="community-decline"),
    path(c + "bans/", views.BanListView.as_view(), name="community-bans"),
    path(c + "bans/<str:username>/", views.UnbanView.as_view(), name="community-unban"),
    path(c + "transfer/", views.TransferOwnershipView.as_view(), name="community-transfer"),
    path(c + "mod-log/", views.ModLogView.as_view(), name="community-mod-log"),
    path(c + "posts/", views.CommunityPostListCreateView.as_view(), name="community-posts"),
    path(c + "posts/pinned/", views.PinnedPostsView.as_view(), name="community-posts-pinned"),
    path("community-posts/<uuid:post_id>/", views.CommunityPostDetailView.as_view(), name="community-post"),
    path("community-posts/<uuid:post_id>/remove/", views.CommunityPostRemoveView.as_view(), name="cpost-remove"),
    path("community-posts/<uuid:post_id>/restore/", views.CommunityPostRestoreView.as_view(), name="cpost-restore"),
    path("community-posts/<uuid:post_id>/pin/", views.CommunityPostPinView.as_view(), name="cpost-pin"),
    path(
        "community-posts/<uuid:post_id>/comments/",
        views.CommunityCommentListCreateView.as_view(),
        name="community-post-comments",
    ),
    path("community-comments/<uuid:comment_id>/", views.CommunityCommentDetailView.as_view(), name="ccomment"),
    path(
        "community-comments/<uuid:comment_id>/remove/", views.CommunityCommentRemoveView.as_view(), name="ccomment-rm"
    ),
]
