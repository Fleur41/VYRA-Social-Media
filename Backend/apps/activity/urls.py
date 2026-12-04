from django.urls import path

from . import views

# Mounted under /api/v1/me/
me_urlpatterns = [
    path("activity/likes/", views.MyLikesView.as_view(), name="activity-likes"),
    path("activity/likes/remove/", views.RemoveLikesView.as_view(), name="activity-likes-remove"),
    path("activity/comments/", views.MyCommentsView.as_view(), name="activity-comments"),
    path("activity/comments/remove/", views.RemoveCommentsView.as_view(), name="activity-comments-remove"),
    path("activity/viewed/", views.RecentlyViewedView.as_view(), name="activity-viewed"),
    path("activity/not-interested/", views.NotInterestedView.as_view(), name="activity-not-interested"),
    path("activity/time/", views.TimeSpentView.as_view(), name="activity-time"),
]
