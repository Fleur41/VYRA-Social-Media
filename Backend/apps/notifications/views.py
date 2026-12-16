from django.shortcuts import get_object_or_404
from drf_spectacular.utils import extend_schema
from rest_framework import generics, status
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.social_graph.selectors import blocked_user_ids

from .models import Device, Notification
from .page_details import FOLLOW_VERBS, follow_states, post_thumbnails
from .serializers import DeviceSerializer, NotificationSerializer, UnreadCountSerializer


def _mine(request):
    from django.db.models import Q

    return Notification.objects.filter(
        Q(actor__isnull=True) | Q(actor__is_active=True), recipient=request.user
    ).exclude(actor_id__in=blocked_user_ids(request.user))


@extend_schema(tags=["notifications"])
class NotificationListView(generics.ListAPIView):
    queryset = Notification.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = NotificationSerializer

    def get_queryset(self):
        return _mine(self.request).select_related("actor", "community", "mission_enrollment__template")

    def paginate_queryset(self, queryset):
        self._page = super().paginate_queryset(queryset)
        return self._page

    def get_serializer_context(self):
        # A page's thumbnails and follow states in a few queries, not a few per row.
        context = super().get_serializer_context()
        page = getattr(self, "_page", None)
        if page is not None:
            context["thumbnails"] = post_thumbnails(self.request.user, {n.post_id for n in page if n.post_id})
            follows = {n.actor_id for n in page if n.actor_id and n.verb in FOLLOW_VERBS}
            context["follow_states"] = follow_states(self.request.user, follows)
        return context


@extend_schema(tags=["notifications"], responses=UnreadCountSerializer)
class UnreadCountView(APIView):
    def get(self, request):
        return Response({"unread": _mine(request).filter(is_read=False).count()})


@extend_schema(tags=["notifications"], request=None, responses={204: None})
class MarkReadView(APIView):
    def post(self, request, notification_id):
        notification = get_object_or_404(Notification, pk=notification_id, recipient=request.user)
        if not notification.is_read:
            notification.is_read = True
            notification.save(update_fields=["is_read", "updated_at"])
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["notifications"], request=None, responses={204: None})
class MarkAllReadView(APIView):
    def post(self, request):
        Notification.objects.filter(recipient=request.user, is_read=False).update(is_read=True)
        return Response(status=status.HTTP_204_NO_CONTENT)


def _session_id(request):
    from apps.accounts.models import LoginSession
    from apps.accounts.sessions import SESSION_CLAIM

    sid = request.auth.get(SESSION_CLAIM) if request.auth is not None else None
    return sid if sid and LoginSession.objects.filter(pk=sid, user=request.user).exists() else None


@extend_schema(tags=["notifications"])
class DeviceRegisterView(APIView):
    """Register this phone's FCM token. Re-registering a token moves it to the current user."""

    @extend_schema(request=DeviceSerializer, responses={201: DeviceSerializer})
    def post(self, request):
        ser = DeviceSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        data = ser.validated_data
        device, _ = Device.objects.update_or_create(
            token=data["token"],
            defaults={
                "user": request.user,
                "session_id": _session_id(request),
                "platform": data.get("platform", Device.Platform.ANDROID),
                "app_version": data.get("app_version", ""),
                "locale": data.get("locale", ""),
            },
        )
        return Response(DeviceSerializer(device).data, status=status.HTTP_201_CREATED)


@extend_schema(tags=["notifications"], responses={204: None})
class DeviceDeleteView(APIView):
    """Unregister on sign-out. Only your own devices."""

    def delete(self, request, device_id):
        get_object_or_404(Device, pk=device_id, user=request.user).delete()
        return Response(status=status.HTTP_204_NO_CONTENT)
