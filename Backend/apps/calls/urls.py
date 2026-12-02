from django.urls import path

from . import views

urlpatterns = [
    path("conversations/<uuid:conversation_id>/calls/", views.CallStartView.as_view(), name="call-start"),
    path("calls/", views.CallHistoryView.as_view(), name="call-history"),
    path("calls/ice-servers/", views.IceServersView.as_view(), name="call-ice-servers"),
    path("calls/<uuid:call_id>/", views.CallDetailView.as_view(), name="call-detail"),
    path("calls/<uuid:call_id>/accept/", views.CallAcceptView.as_view(), name="call-accept"),
    path("calls/<uuid:call_id>/decline/", views.CallDeclineView.as_view(), name="call-decline"),
    path("calls/<uuid:call_id>/leave/", views.CallLeaveView.as_view(), name="call-leave"),
]
