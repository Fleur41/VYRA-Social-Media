from django.urls import path

from . import views

urlpatterns = [
    path("support/problems/", views.ReportProblemView.as_view(), name="support-report-problem"),
]

# Mounted under /api/v1/me/
me_urlpatterns = [
    path("problems/", views.MyProblemReportsView.as_view(), name="me-problems"),
]
