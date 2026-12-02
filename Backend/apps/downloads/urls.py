from django.urls import path

from . import views

urlpatterns = [
    path("posts/<uuid:post_id>/download/", views.MediaDownloadView.as_view(), name="post-download"),
    path("posts/<uuid:post_id>/download-audio/", views.AudioDownloadView.as_view(), name="post-download-audio"),
    path("posts/<uuid:post_id>/actions/", views.PostActionsView.as_view(), name="post-actions"),
    path("downloads/<str:token>/", views.SignedFileView.as_view(), name="download-file"),
]
