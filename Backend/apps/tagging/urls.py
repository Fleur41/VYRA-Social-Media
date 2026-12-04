from django.urls import path

from . import views

urlpatterns = [
    path("posts/<uuid:post_id>/tags/", views.PostTagsView.as_view(), name="post-tags"),
    path("posts/<uuid:post_id>/tags/me/", views.MyTagView.as_view(), name="post-tag-me"),
    path("posts/<uuid:post_id>/tags/me/approve/", views.ApproveTagView.as_view(), name="post-tag-approve"),
    path("mentions/suggest/", views.MentionSuggestView.as_view(), name="mention-suggest"),
]

# Mounted under /api/v1/users/<username>/
user_urlpatterns = [
    path("tagged/", views.TaggedPostsView.as_view(), name="user-tagged"),
]

# Mounted under /api/v1/me/
me_urlpatterns = [
    path("tags/pending/", views.PendingTagsView.as_view(), name="me-tags-pending"),
]
