from drf_spectacular.utils import extend_schema
from rest_framework import generics, status
from rest_framework.response import Response

from .models import Report
from .serializers import ReportCreateSerializer, ReportSerializer


@extend_schema(tags=["moderation"])
class ReportListCreateView(generics.ListCreateAPIView):
    """List my reports or report a post, comment or user."""

    queryset = Report.objects.none()  # schema hint; real queryset in get_queryset()

    throttle_scope = "reports"

    def get_serializer_class(self):
        return ReportCreateSerializer if self.request.method == "POST" else ReportSerializer

    def get_queryset(self):
        return Report.objects.filter(reporter=self.request.user)

    def get_throttles(self):
        if self.request.method != "POST":
            self.throttle_scope = None
        return super().get_throttles()

    @extend_schema(request=ReportCreateSerializer, responses={201: ReportSerializer})
    def post(self, request, *args, **kwargs):
        ser = ReportCreateSerializer(data=request.data, context={"request": request})
        ser.is_valid(raise_exception=True)
        data = ser.validated_data
        kind, target = data["target_type"], data["target"]
        report = Report.objects.create(
            reporter=request.user,
            reason=data["reason"],
            details=data["details"],
            post=target if kind == "post" else None,
            comment=target if kind == "comment" else None,
            reported_user=target if kind == "user" else getattr(target, "author", None),
        )
        return Response(ReportSerializer(report).data, status=status.HTTP_201_CREATED)
