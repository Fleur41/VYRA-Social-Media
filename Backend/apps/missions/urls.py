from django.urls import path

from . import views

urlpatterns = [
    path("missions/", views.MissionListView.as_view(), name="missions"),
    path("missions/suggested/", views.SuggestedMissionsView.as_view(), name="missions-suggested"),
    path("missions/<slug:slug>/", views.MissionDetailView.as_view(), name="mission-detail"),
    path("missions/<slug:slug>/join/", views.MissionJoinView.as_view(), name="mission-join"),
    path("me/missions/", views.MyMissionsView.as_view(), name="my-missions"),
    path("me/points/", views.MyPointsView.as_view(), name="my-points"),
    path("me/missions/<uuid:enrollment_id>/", views.MyMissionDetailView.as_view(), name="my-mission-detail"),
    path("me/missions/<uuid:enrollment_id>/pause/", views.MissionPauseView.as_view(), name="my-mission-pause"),
    path("me/missions/<uuid:enrollment_id>/resume/", views.MissionResumeView.as_view(), name="my-mission-resume"),
    path("me/missions/<uuid:enrollment_id>/cancel/", views.MissionCancelView.as_view(), name="my-mission-cancel"),
    path(
        "me/missions/<uuid:enrollment_id>/steps/<int:step_id>/complete/",
        views.StepCompleteView.as_view(),
        name="my-mission-step-complete",
    ),
]
