from django.urls import path

from . import views

urlpatterns = [
    path("stories/", views.StoryCreateView.as_view(), name="story-create"),
    path("stories/tray/", views.StoryTrayView.as_view(), name="story-tray"),
    path("stories/<uuid:story_id>/", views.StoryDetailView.as_view(), name="story-detail"),
    path("stories/<uuid:story_id>/view/", views.StoryMarkViewedView.as_view(), name="story-view"),
    path("stories/<uuid:story_id>/viewers/", views.StoryViewersView.as_view(), name="story-viewers"),
    path("stories/<uuid:story_id>/react/", views.StoryReactView.as_view(), name="story-react"),
    path("stories/<uuid:story_id>/reply/", views.StoryReplyView.as_view(), name="story-reply"),
]

# Mounted under /api/v1/users/<username>/
user_urlpatterns = [
    path("stories/", views.UserStoriesView.as_view(), name="user-stories"),
]
