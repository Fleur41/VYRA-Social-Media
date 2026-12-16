from django.urls import path

from . import views

urlpatterns = [
    path("posts/<uuid:post_id>/like/", views.LikeView.as_view(), name="post-like"),
    path("posts/<uuid:post_id>/likes/", views.LikersView.as_view(), name="post-likers"),
    path("posts/<uuid:post_id>/comments/", views.CommentListCreateView.as_view(), name="post-comments"),
    path("posts/<uuid:post_id>/save/", views.SaveView.as_view(), name="post-save"),
    path("posts/<uuid:post_id>/hide/", views.HideView.as_view(), name="post-hide"),
    path("comments/<uuid:comment_id>/", views.CommentDetailView.as_view(), name="comment-detail"),
    path("comments/<uuid:comment_id>/like/", views.CommentLikeView.as_view(), name="comment-like"),
    path("comments/<uuid:comment_id>/replies/", views.CommentRepliesView.as_view(), name="comment-replies"),
    path("comments/<uuid:comment_id>/approve/", views.CommentApproveView.as_view(), name="comment-approve"),
]

# Mounted under /api/v1/me/
me_urlpatterns = [
    path("saved/", views.SavedPostsView.as_view(), name="me-saved"),
]
