from django.urls import path

from . import views

# "Why am I seeing this?" stays at posts/<id>/why/ (apps/auri) and uses explain.why().
urlpatterns = []

# Mounted under /api/v1/me/
me_urlpatterns = [
    path("recommendations/", views.RecommendationSummaryView.as_view(), name="me-recommendations"),
    path("recommendations/reset/", views.ResetRecommendationsView.as_view(), name="me-recommendations-reset"),
]
