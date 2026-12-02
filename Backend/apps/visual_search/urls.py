from django.urls import path

from . import views

urlpatterns = [
    path("posts/<uuid:post_id>/similar/", views.SimilarToPostView.as_view(), name="post-similar"),
    path("visual-search/", views.SimilarToImageView.as_view(), name="visual-search"),
]
