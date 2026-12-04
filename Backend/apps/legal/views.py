from drf_spectacular.utils import extend_schema
from rest_framework.permissions import AllowAny
from rest_framework.response import Response
from rest_framework.views import APIView

from . import services
from .models import LegalDocument
from .serializers import AcceptSerializer, LegalDocumentSerializer, MyLegalStatusSerializer


def _status(user):
    pending = services.pending_for(user)
    return {"acceptance_required": bool(pending), "pending": pending, "current": services.current_documents()}


@extend_schema(tags=["legal"], responses=LegalDocumentSerializer(many=True))
class CurrentDocumentsView(APIView):
    """Current Terms, Privacy Policy and Community Guidelines (for the sign-up screen and Settings)."""

    permission_classes = [AllowAny]
    authentication_classes = []

    def get(self, request):
        return Response(LegalDocumentSerializer(services.current_documents(), many=True).data)


@extend_schema(tags=["legal"])
class MyLegalStatusView(APIView):
    """What you've accepted and what's waiting. When `acceptance_required`, show the accept screen."""

    @extend_schema(responses=MyLegalStatusSerializer)
    def get(self, request):
        return Response(MyLegalStatusSerializer(_status(request.user)).data)


@extend_schema(tags=["legal"], request=AcceptSerializer, responses=MyLegalStatusSerializer)
class AcceptView(APIView):
    """Accept current document versions (after an update)."""

    def post(self, request):
        ser = AcceptSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        ids = ser.validated_data["document_ids"]
        docs = list(LegalDocument.objects.filter(pk__in=ids))
        if len(docs) != len(set(ids)):
            from rest_framework.exceptions import ValidationError

            raise ValidationError({"document_ids": ["Unknown document."]})
        services.accept(request.user, docs, request)
        return Response(MyLegalStatusSerializer(_status(request.user)).data)
