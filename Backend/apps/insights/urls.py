from django.urls import path

from . import views

urlpatterns = [
    path("views/", views.RecordViewsView.as_view(), name="record-views"),
    path("posts/<uuid:post_id>/share/", views.SharePostView.as_view(), name="post-share"),
    path("posts/<uuid:post_id>/insights/", views.PostInsightsView.as_view(), name="post-insights"),
]
