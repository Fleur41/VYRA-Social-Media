from drf_spectacular.utils import extend_schema
from rest_framework import generics, status
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.messaging.selectors import get_membership

from . import services
from .ice import ice_servers_for
from .models import CallSession
from .serializers import CallSerializer, CallStartSerializer, IceConfigSerializer


@extend_schema(tags=["calls"], request=CallStartSerializer, responses={201: CallSerializer})
class CallStartView(APIView):
    throttle_scope = "calls"

    def post(self, request, conversation_id):
        ser = CallStartSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        call = services.start_call(get_membership(request.user, conversation_id), ser.validated_data["kind"])
        return Response(CallSerializer(call).data, status=status.HTTP_201_CREATED)


@extend_schema(tags=["calls"])
class CallHistoryView(generics.ListAPIView):
    """Your call log, newest first."""

    queryset = CallSession.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = CallSerializer

    def get_queryset(self):
        return (
            CallSession.objects.filter(participants__user=self.request.user)
            .select_related("initiator")
            .prefetch_related("participants__user")
            .order_by("-created_at")
        )


@extend_schema(tags=["calls"], responses=CallSerializer)
class CallDetailView(APIView):
    def get(self, request, call_id):
        return Response(CallSerializer(services.get_call_for(request.user, call_id)).data)


def _call_action(fn, doc):
    @extend_schema(tags=["calls"], request=None, responses=CallSerializer, description=doc)
    class _View(APIView):
        def post(self, request, call_id):
            return Response(CallSerializer(fn(request.user, call_id)).data)

    _View.__name__ = f"Call{fn.__name__.title()}View"
    return _View


CallAcceptView = _call_action(services.accept, "Answer an incoming call (then start the WebRTC exchange).")
CallDeclineView = _call_action(services.decline, "Decline an incoming call.")
CallLeaveView = _call_action(services.leave, "Hang up, or cancel a call nobody has answered yet.")


@extend_schema(tags=["calls"], responses=IceConfigSerializer)
class IceServersView(APIView):
    """STUN/TURN servers for RTCPeerConnection. TURN credentials are short-lived."""

    def get(self, request):
        return Response(ice_servers_for(request.user))
