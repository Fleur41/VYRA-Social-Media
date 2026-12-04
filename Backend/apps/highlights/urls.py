from django.urls import path

from . import views

urlpatterns = [
    path("highlights/", views.HighlightCreateView.as_view(), name="highlight-create"),
    path("highlights/<uuid:highlight_id>/", views.HighlightDetailView.as_view(), name="highlight-detail"),
    path("highlights/<uuid:highlight_id>/stories/", views.HighlightStoriesView.as_view(), name="highlight-stories"),
    path(
        "highlights/<uuid:highlight_id>/stories/<uuid:story_id>/",
        views.HighlightStoryDetailView.as_view(),
        name="highlight-story",
    ),
]

# Mounted under /api/v1/users/<username>/
user_urlpatterns = [
    path("highlights/", views.UserHighlightsView.as_view(), name="user-highlights"),
]

# Mounted under /api/v1/me/
me_urlpatterns = [
    path("stories/archive/", views.StoryArchiveView.as_view(), name="me-story-archive"),
]
