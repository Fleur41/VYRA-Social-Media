from django.db.models import Prefetch
from drf_spectacular.utils import OpenApiParameter, extend_schema
from rest_framework import generics, status
from rest_framework.exceptions import NotFound
from rest_framework.response import Response
from rest_framework.views import APIView

from . import services
from .models import MissionEnrollment, MissionTemplate, PointsEntry, StepProgress
from .serializers import (
    EnrollmentSerializer,
    JoinSerializer,
    MissionSummarySerializer,
    MissionTemplateSerializer,
    PointsSerializer,
    ReminderUpdateSerializer,
    SuggestedMissionSerializer,
    SuggestionsSerializer,
)


def _enrollments(user):
    return (
        MissionEnrollment.objects.filter(user=user)
        .select_related("template")
        .prefetch_related(Prefetch("progress", queryset=StepProgress.objects.select_related("step")))
        .order_by("-created_at")
    )


def _mine(request, enrollment_id):
    enrollment = _enrollments(request.user).filter(pk=enrollment_id).first()
    if enrollment is None:
        raise NotFound("Mission not found.")
    return enrollment


@extend_schema(tags=["missions"], parameters=[OpenApiParameter("category", str)])
class MissionListView(generics.ListAPIView):
    serializer_class = MissionSummarySerializer
    pagination_class = None

    def get_queryset(self):
        qs = MissionTemplate.objects.filter(is_active=True).prefetch_related("steps")
        category = self.request.query_params.get("category")
        return qs.filter(category=category) if category else qs


@extend_schema(tags=["missions"], responses=SuggestionsSerializer)
class SuggestedMissionsView(APIView):
    """Why these? Matched interests are listed per mission; nothing else is used."""

    def get(self, request):
        templates, personalized, reasons = services.suggested_for(request.user)
        explanation = (
            "Matched to the interests you selected. Change them in Settings → Interests."
            if personalized
            else "Popular starter missions. Turn on personalization and pick interests for tailored picks."
        )
        data = {
            "personalized": personalized,
            "explanation": explanation,
            "results": SuggestedMissionSerializer(templates, many=True, context={"reasons": reasons}).data,
        }
        return Response(data)


@extend_schema(tags=["missions"], responses=MissionTemplateSerializer)
class MissionDetailView(APIView):
    def get(self, request, slug):
        return Response(MissionTemplateSerializer(services.get_template(slug)).data)


@extend_schema(tags=["missions"], request=JoinSerializer, responses={201: EnrollmentSerializer})
class MissionJoinView(APIView):
    def post(self, request, slug):
        ser = JoinSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        enrollment = services.join(request.user, services.get_template(slug), **ser.validated_data)
        return Response(EnrollmentSerializer(_mine(request, enrollment.pk)).data, status=status.HTTP_201_CREATED)


@extend_schema(tags=["missions"], parameters=[OpenApiParameter("status", str)])
class MyMissionsView(generics.ListAPIView):
    queryset = MissionEnrollment.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = EnrollmentSerializer

    def get_queryset(self):
        qs = _enrollments(self.request.user)
        wanted = self.request.query_params.get("status")
        return qs.filter(status=wanted) if wanted else qs


@extend_schema(tags=["missions"])
class MyMissionDetailView(APIView):
    @extend_schema(responses=EnrollmentSerializer)
    def get(self, request, enrollment_id):
        return Response(EnrollmentSerializer(_mine(request, enrollment_id)).data)

    @extend_schema(request=ReminderUpdateSerializer, responses=EnrollmentSerializer)
    def patch(self, request, enrollment_id):
        enrollment = _mine(request, enrollment_id)
        ser = ReminderUpdateSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        for field, value in ser.validated_data.items():
            setattr(enrollment, field, value)
        enrollment.save(update_fields=[*ser.validated_data.keys(), "updated_at"])
        return Response(EnrollmentSerializer(_mine(request, enrollment_id)).data)


def _transition(fn, doc):
    @extend_schema(tags=["missions"], request=None, responses=EnrollmentSerializer, description=doc)
    class _View(APIView):
        def post(self, request, enrollment_id):
            fn(_mine(request, enrollment_id))
            return Response(EnrollmentSerializer(_mine(request, enrollment_id)).data)

    _View.__name__ = f"Mission{fn.__name__.title()}View"
    return _View


MissionPauseView = _transition(services.pause, "Pause: reminders stop and activity doesn't count until resumed.")
MissionResumeView = _transition(services.resume, "Resume a paused mission.")
MissionCancelView = _transition(services.cancel, "Leave the mission. You can join it again later.")


@extend_schema(tags=["missions"], request=None, responses=EnrollmentSerializer)
class StepCompleteView(APIView):
    """Only for 'manual' steps; the others complete from real activity."""

    def post(self, request, enrollment_id, step_id):
        services.complete_manual_step(_mine(request, enrollment_id), step_id)
        return Response(EnrollmentSerializer(_mine(request, enrollment_id)).data)


@extend_schema(tags=["missions"], responses=PointsSerializer)
class MyPointsView(APIView):
    """Points from completed missions: each mission pays once per person."""

    def get(self, request):
        recent = PointsEntry.objects.filter(user=request.user).select_related("template")[:50]
        return Response(PointsSerializer({"total": services.points_total(request.user), "recent": recent}).data)
