from django.urls import path

from . import views

urlpatterns = [
    path("reports/", views.ReportListCreateView.as_view(), name="reports"),
    path("me/moderation/", views.MyActionsView.as_view(), name="my-moderation"),
    path("me/moderation/<uuid:action_id>/appeal/", views.MyAppealView.as_view(), name="my-moderation-appeal"),
    path("moderation/suspension/", views.SuspensionStatusView.as_view(), name="suspension-status"),
    path("moderation/suspension/appeal/", views.SuspensionAppealView.as_view(), name="suspension-appeal"),
    path("moderation/queue/", views.QueueView.as_view(), name="moderation-queue"),
    path("moderation/queue/<uuid:report_id>/", views.QueueItemView.as_view(), name="moderation-queue-item"),
    path("moderation/queue/<uuid:report_id>/claim/", views.ClaimView.as_view(), name="moderation-claim"),
    path("moderation/queue/<uuid:report_id>/resolve/", views.ResolveView.as_view(), name="moderation-resolve"),
    path("moderation/appeals/", views.AppealQueueView.as_view(), name="moderation-appeals"),
    path("moderation/appeals/<uuid:appeal_id>/decide/", views.AppealDecideView.as_view(), name="moderation-decide"),
]
