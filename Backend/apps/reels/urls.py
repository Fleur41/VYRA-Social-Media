from django.urls import path

from . import views

urlpatterns = [
    path("reels/", views.ReelsFeedView.as_view(), name="reels-feed"),
    path("reels/create/", views.ReelCreateView.as_view(), name="reel-create"),
    path("reels/<uuid:post_id>/", views.ReelDetailView.as_view(), name="reel-detail"),
    path("audio/<uuid:audio_id>/", views.AudioDetailView.as_view(), name="audio-detail"),
    path("audio/<uuid:audio_id>/reels/", views.AudioReelsView.as_view(), name="audio-reels"),
]
