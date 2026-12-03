from django.urls import path

from . import views

urlpatterns = [
    path("search/", views.SearchTopView.as_view(), name="search-top"),
    path("search/users/", views.SearchUsersView.as_view(), name="search-users"),
    path("search/hashtags/", views.SearchHashtagsView.as_view(), name="search-hashtags"),
    path("search/communities/", views.SearchCommunitiesView.as_view(), name="search-communities"),
    path("search/posts/", views.SearchPostsView.as_view(), name="search-posts"),
    path("explore/", views.ForYouView.as_view(), name="explore-for-you"),
    path("explore/trending/", views.TrendingPostsView.as_view(), name="explore-trending"),
    path("explore/reels/", views.PopularReelsView.as_view(), name="explore-reels"),
    path("explore/hashtags/", views.TrendingHashtagsView.as_view(), name="explore-hashtags"),
    path("explore/topics/", views.TopicListView.as_view(), name="explore-topics"),
    path("explore/topics/<slug:slug>/", views.TopicPostsView.as_view(), name="explore-topic"),
]
