from django.shortcuts import get_object_or_404
from drf_spectacular.utils import extend_schema
from rest_framework import generics, status
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.social_graph.selectors import blocked_user_ids

from .models import Notification
from .serializers import NotificationSerializer, UnreadCountSerializer


def _mine(request):
    return Notification.objects.filter(recipient=request.user, actor__is_active=True).exclude(
        actor_id__in=blocked_user_ids(request.user)
    )


@extend_schema(tags=["notifications"])
class NotificationListView(generics.ListAPIView):
    queryset = Notification.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = NotificationSerializer

    def get_queryset(self):
        return _mine(self.request).select_related("actor")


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
