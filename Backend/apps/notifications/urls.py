from django.urls import path

from . import views

urlpatterns = [
    path("notifications/", views.NotificationListView.as_view(), name="notifications"),
    path("notifications/unread-count/", views.UnreadCountView.as_view(), name="notifications-unread-count"),
    path("notifications/read-all/", views.MarkAllReadView.as_view(), name="notifications-read-all"),
    path("notifications/<uuid:notification_id>/read/", views.MarkReadView.as_view(), name="notification-read"),
    path("devices/", views.DeviceRegisterView.as_view(), name="device-register"),
    path("devices/<uuid:device_id>/", views.DeviceDeleteView.as_view(), name="device-delete"),
]
