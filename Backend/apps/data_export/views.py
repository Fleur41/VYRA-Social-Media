from django.core import signing as dj_signing
from django.http import FileResponse
from drf_spectacular.utils import extend_schema
from rest_framework import status
from rest_framework.exceptions import NotFound
from rest_framework.permissions import AllowAny
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.accounts.models import SecurityEvent
from apps.accounts.services import record_event

from . import services, signing
from .models import DataExport
from .serializers import DataExportSerializer, ExportRequestSerializer


@extend_schema(tags=["account"])
class MyExportView(APIView):
    """Download your data. Ask with your password; it's prepared in the background (push when ready)."""

    @extend_schema(responses={200: DataExportSerializer, 204: None}, description="Your latest export; 204 if none.")
    def get(self, request):
        latest = DataExport.objects.filter(user=request.user).order_by("-created_at").first()
        if latest is None:
            return Response(status=status.HTTP_204_NO_CONTENT)
        return Response(DataExportSerializer(latest, context={"request": request}).data)

    @extend_schema(request=ExportRequestSerializer, responses={202: DataExportSerializer})
    def post(self, request):
        ser = ExportRequestSerializer(data=request.data, context={"request": request})
        ser.is_valid(raise_exception=True)
        export = services.request_export(request.user)
        record_event(request.user, SecurityEvent.Type.DATA_EXPORT_REQUESTED, request)
        return Response(
            DataExportSerializer(export, context={"request": request}).data, status=status.HTTP_202_ACCEPTED
        )


@extend_schema(exclude=True)
class ExportFileView(APIView):
    """Streams an export for a valid, unexpired signed token (local storage only)."""

    permission_classes = [AllowAny]
    authentication_classes = []

    def get(self, request, token):
        try:
            data = signing.read_token(token)
        except dj_signing.BadSignature as exc:  # includes SignatureExpired
            raise NotFound("This download link is invalid or has expired.") from exc
        export = DataExport.objects.filter(
            pk=data["e"], user_id=data["u"], user__is_active=True, status=DataExport.Status.READY
        ).first()
        if export is None or not export.file:
            raise NotFound("Export not found.")
        return FileResponse(
            export.file.open("rb"), as_attachment=True, filename="vyra-data.zip", content_type="application/zip"
        )
