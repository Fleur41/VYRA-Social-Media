from drf_spectacular.utils import extend_schema
from rest_framework import generics, status
from rest_framework.parsers import FormParser, JSONParser, MultiPartParser
from rest_framework.response import Response
from rest_framework.views import APIView

from . import services
from .models import ProblemReport
from .serializers import ProblemReportCreateSerializer, ProblemReportSerializer


@extend_schema(tags=["support"])
class ReportProblemView(APIView):
    """Report a problem to the VYRA team (abuse goes to reports/ instead). Screenshot optional, EXIF removed."""

    parser_classes = [MultiPartParser, FormParser, JSONParser]
    throttle_scope = "support"

    @extend_schema(
        request={
            "multipart/form-data": ProblemReportCreateSerializer,
            "application/json": ProblemReportCreateSerializer,
        },
        responses={201: ProblemReportSerializer},
    )
    def post(self, request):
        ser = ProblemReportCreateSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        report = services.report_problem(request.user, **ser.validated_data)
        return Response(
            ProblemReportSerializer(report, context={"request": request}).data, status=status.HTTP_201_CREATED
        )


@extend_schema(tags=["support"])
class MyProblemReportsView(generics.ListAPIView):
    """Your problem reports and the team's replies, newest first."""

    serializer_class = ProblemReportSerializer
    queryset = ProblemReport.objects.none()  # schema hint

    def get_queryset(self):
        return ProblemReport.objects.filter(user=self.request.user)
