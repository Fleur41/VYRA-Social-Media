"""
LiveKit tells us when someone connects. A token handed out earlier still opens a connection after
its holder is removed, blocked or the live has ended, so everyone is checked again as they connect.
"""

from django.conf import settings
from drf_spectacular.utils import extend_schema
from rest_framework import status
from rest_framework.exceptions import NotFound, PermissionDenied
from rest_framework.permissions import AllowAny
from rest_framework.response import Response
from rest_framework.views import APIView

from . import services
from .providers import get_provider
from .providers.livekit import InvalidWebhook, read_webhook


@extend_schema(exclude=True)
class LiveKitWebhookView(APIView):
    """Called by LiveKit, not the app. Signed with the LiveKit API secret."""

    permission_classes = [AllowAny]
    authentication_classes = []
    throttle_classes = []  # every event comes from the same server; unsigned calls stop at the signature

    def post(self, request):
        if settings.LIVE_PROVIDER != "livekit":
            raise NotFound()
        try:
            event = read_webhook(request.headers.get("Authorization", ""), request.body)
        except InvalidWebhook as exc:
            raise PermissionDenied("Invalid signature.") from exc
        if event.get("event") == "participant_joined":
            room = (event.get("room") or {}).get("name", "")
            identity = (event.get("participant") or {}).get("identity", "")
            if not services.enforce_access(get_provider(), room, identity):
                return Response(status=status.HTTP_503_SERVICE_UNAVAILABLE)  # LiveKit retries
        return Response(status=status.HTTP_204_NO_CONTENT)
