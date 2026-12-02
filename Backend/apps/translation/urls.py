from django.urls import path

from . import views

urlpatterns = [
    path("translate/", views.TranslateView.as_view(), name="translate"),
    path(
        "translations/<uuid:translation_id>/feedback/",
        views.TranslationFeedbackView.as_view(),
        name="translation-feedback",
    ),
    path("languages/", views.LanguagesView.as_view(), name="languages"),
]
