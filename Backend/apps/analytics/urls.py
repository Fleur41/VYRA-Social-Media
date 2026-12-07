from django.urls import path

from . import views

urlpatterns = [
    path("analytics/metrics/", views.MetricListView.as_view(), name="analytics-metrics"),
    path("analytics/daily/", views.DailyMetricsView.as_view(), name="analytics-daily"),
]
