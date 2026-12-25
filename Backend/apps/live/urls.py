from django.urls import path

from . import views, webhooks

s = "lives/<uuid:session_id>/"
urlpatterns = [
    path("live/webhooks/livekit/", webhooks.LiveKitWebhookView.as_view(), name="livekit-webhook"),
    path("lives/", views.LiveListCreateView.as_view(), name="lives"),
    path(s, views.LiveDetailView.as_view(), name="live-detail"),
    path(s + "start/", views.LiveStartView.as_view(), name="live-start"),
    path(s + "reminder/", views.LiveReminderView.as_view(), name="live-reminder"),
    path(s + "end/", views.LiveEndView.as_view(), name="live-end"),
    path(s + "join/", views.LiveJoinView.as_view(), name="live-join"),
    path(s + "leave/", views.LiveLeaveView.as_view(), name="live-leave"),
    path(s + "viewers/", views.LiveViewerListView.as_view(), name="live-viewers"),
    path(s + "viewers/<str:username>/remove/", views.LiveViewerRemoveView.as_view(), name="live-viewer-remove"),
    path(s + "comments/", views.LiveCommentListCreateView.as_view(), name="live-comments"),
    path("live-comments/<uuid:comment_id>/", views.LiveCommentDetailView.as_view(), name="live-comment"),
]
