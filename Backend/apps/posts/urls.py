from django.urls import path

from . import views

urlpatterns = [
    path("media/", views.MediaUploadView.as_view(), name="media-upload"),
    path("media/<uuid:media_id>/", views.MediaDeleteView.as_view(), name="media-delete"),
    path("posts/", views.PostCreateView.as_view(), name="post-create"),
    path("posts/<uuid:post_id>/", views.PostDetailView.as_view(), name="post-detail"),
    path("posts/<uuid:post_id>/repost/", views.RepostView.as_view(), name="post-repost"),
    path("feed/", views.FeedView.as_view(), name="feed"),
    path("hashtags/<str:name>/posts/", views.HashtagPostsView.as_view(), name="hashtag-posts"),
]

# Mounted under /api/v1/users/<username>/
user_urlpatterns = [
    path("posts/", views.UserPostsView.as_view(), name="user-posts"),
]

# Mounted under /api/v1/me/
me_urlpatterns = [
    path("archive/", views.ArchiveView.as_view(), name="me-archive"),
]
