from django.db.models import Count, OuterRef, Subquery
from django.db.models.functions import Coalesce
from django.shortcuts import get_object_or_404
from drf_spectacular.utils import OpenApiParameter, extend_schema
from rest_framework import generics, status
from rest_framework.exceptions import NotFound
from rest_framework.permissions import AllowAny
from rest_framework.response import Response
from rest_framework.views import APIView

from common.pagination import DefaultCursorPagination

from . import services, targets
from .models import Appeal, ModerationAction, Report
from .permissions import IsModerator
from .serializers import (
    ActionSerializer,
    AppealCreateSerializer,
    AppealDecisionSerializer,
    AppealStatusSerializer,
    MyActionSerializer,
    QueueItemSerializer,
    ReportCreateSerializer,
    ReportSerializer,
    ResolveResultSerializer,
    ResolveSerializer,
    StaffAppealSerializer,
    SuspensionAccessSerializer,
    SuspensionAppealSerializer,
    SuspensionStatusSerializer,
)

RS = Report.Status


@extend_schema(tags=["moderation"])
class ReportListCreateView(generics.ListAPIView):
    """List my reports or report content or an account. Reporting the same thing twice returns the first report."""

    queryset = Report.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = ReportSerializer
    throttle_scope = "reports"

    def get_queryset(self):
        return Report.objects.filter(reporter=self.request.user)

    def get_throttles(self):
        if self.request.method != "POST":
            self.throttle_scope = None
        return super().get_throttles()

    @extend_schema(request=ReportCreateSerializer, responses={201: ReportSerializer})
    def post(self, request, *args, **kwargs):
        ser = ReportCreateSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        data = ser.validated_data
        target = targets.resolve(request.user, data["target_type"], data["target_id"])
        report = services.file_report(request.user, target, data["reason"], data["details"])
        return Response(ReportSerializer(report).data, status=status.HTTP_201_CREATED)


# --- staff queue ---------------------------------------------------------------------------


class OldestFirstPagination(DefaultCursorPagination):
    ordering = ("created_at", "id")


def _queue_qs():
    same_target_open = (
        Report.objects.filter(
            target_type=OuterRef("target_type"), target_id=OuterRef("target_id"), status__in=[RS.OPEN, RS.REVIEWING]
        )
        .order_by()
        .values("target_type")
        .annotate(n=Count("pk"))
        .values("n")
    )
    prior = (
        ModerationAction.objects.filter(target_user=OuterRef("reported_user"), reversed_at__isnull=True)
        .order_by()
        .values("target_user")
        .annotate(n=Count("pk"))
        .values("n")
    )
    return Report.objects.select_related("reported_user", "assigned_to").annotate(
        open_reports_on_target=Coalesce(Subquery(same_target_open[:1]), 0),
        prior_actions_against_user=Coalesce(Subquery(prior[:1]), 0),
    )


@extend_schema(
    tags=["moderation-staff"],
    parameters=[
        OpenApiParameter("status", str, enum=[c[0] for c in RS.choices], description="Default: open and reviewing"),
        OpenApiParameter("target_type", str, enum=[c[0] for c in Report.TargetType.choices]),
        OpenApiParameter("reason", str, enum=[c[0] for c in Report.Reason.choices]),
    ],
)
class QueueView(generics.ListAPIView):
    """The moderation queue, oldest first. Reporters' identities are never included."""

    permission_classes = [IsModerator]
    queryset = Report.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = QueueItemSerializer
    pagination_class = OldestFirstPagination

    def get_queryset(self):
        params = self.request.query_params
        qs = _queue_qs()
        wanted = params.get("status")
        qs = qs.filter(status=wanted) if wanted else qs.filter(status__in=[RS.OPEN, RS.REVIEWING])
        if target_type := params.get("target_type"):
            qs = qs.filter(target_type=target_type)
        if reason := params.get("reason"):
            qs = qs.filter(reason=reason)
        return qs


def _queue_item(report_id):
    return get_object_or_404(_queue_qs(), pk=report_id)


@extend_schema(tags=["moderation-staff"], responses=QueueItemSerializer)
class QueueItemView(APIView):
    permission_classes = [IsModerator]

    def get(self, request, report_id):
        return Response(QueueItemSerializer(_queue_item(report_id)).data)


@extend_schema(tags=["moderation-staff"], request=None, responses=QueueItemSerializer)
class ClaimView(APIView):
    """Mark a report as under review by you, so other moderators skip it."""

    permission_classes = [IsModerator]

    def post(self, request, report_id):
        services.claim(request.user, get_object_or_404(Report, pk=report_id))
        return Response(QueueItemSerializer(_queue_item(report_id)).data)


@extend_schema(tags=["moderation-staff"], request=ResolveSerializer, responses=ResolveResultSerializer)
class ResolveView(APIView):
    """Decide a report. `note` is shown to the affected person; `internal_note` stays with staff."""

    permission_classes = [IsModerator]

    def post(self, request, report_id):
        report = get_object_or_404(Report, pk=report_id)
        ser = ResolveSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        data = ser.validated_data
        _, action = services.resolve_report(request.user, report, data.pop("decision"), **data)
        return Response(
            {
                "report": QueueItemSerializer(_queue_item(report_id)).data,
                "action": ActionSerializer(action).data if action else None,
            }
        )


@extend_schema(
    tags=["moderation-staff"],
    parameters=[
        OpenApiParameter("status", str, enum=[c[0] for c in Appeal.Status.choices], description="Default: open")
    ],
)
class AppealQueueView(generics.ListAPIView):
    permission_classes = [IsModerator]
    queryset = Appeal.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = StaffAppealSerializer
    pagination_class = OldestFirstPagination

    def get_queryset(self):
        wanted = self.request.query_params.get("status", Appeal.Status.OPEN)
        return Appeal.objects.filter(status=wanted).select_related("user", "action")


@extend_schema(tags=["moderation-staff"], request=AppealDecisionSerializer, responses=StaffAppealSerializer)
class AppealDecideView(APIView):
    """Uphold or overturn. Overturning restores removed content or lifts the suspension."""

    permission_classes = [IsModerator]

    def post(self, request, appeal_id):
        appeal = get_object_or_404(Appeal, pk=appeal_id)
        ser = AppealDecisionSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        appeal = services.decide_appeal(request.user, appeal, **ser.validated_data)
        return Response(StaffAppealSerializer(appeal).data)


# --- the affected person ------------------------------------------------------------------


@extend_schema(tags=["moderation"])
class MyActionsView(generics.ListAPIView):
    """Decisions about my account or content, with the reason and whether I can still appeal."""

    queryset = ModerationAction.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = MyActionSerializer

    def get_queryset(self):
        return ModerationAction.objects.filter(target_user=self.request.user).select_related("report", "appeal")


@extend_schema(tags=["moderation"], request=AppealCreateSerializer, responses={201: AppealStatusSerializer})
class MyAppealView(APIView):
    """Appeal a decision once, within MODERATION_APPEAL_DAYS. A different moderator reviews it."""

    throttle_scope = "reports"

    def post(self, request, action_id):
        action = ModerationAction.objects.filter(pk=action_id, target_user=request.user).first()
        if action is None:
            raise NotFound("Decision not found.")
        ser = AppealCreateSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        appeal = services.appeal(request.user, action, ser.validated_data["message"])
        return Response(AppealStatusSerializer(appeal).data, status=status.HTTP_201_CREATED)


def _suspension_for(data):
    if data.get("token"):
        user, suspension = services.suspended_account_by_token(data["token"])
    else:
        user, suspension = services.suspended_account(data["login"], data["password"])
    if user is None:
        raise NotFound("No suspension found for these details.")
    return user, suspension


@extend_schema(tags=["moderation"], request=SuspensionAccessSerializer, responses=SuspensionStatusSerializer)
class SuspensionStatusView(APIView):
    """**public** – a suspended person can't sign in; with their password, or the token their
    refused sign-in returned, they can see why here."""

    permission_classes = [AllowAny]
    authentication_classes = []
    throttle_scope = "auth_login"

    def post(self, request):
        ser = SuspensionAccessSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        _, suspension = _suspension_for(ser.validated_data)
        return Response({"suspended": True, "action": MyActionSerializer(suspension).data})


@extend_schema(tags=["moderation"], request=SuspensionAppealSerializer, responses={201: AppealStatusSerializer})
class SuspensionAppealView(APIView):
    """**public** – appeal a suspension without signing in."""

    permission_classes = [AllowAny]
    authentication_classes = []
    throttle_scope = "auth_login"

    def post(self, request):
        ser = SuspensionAppealSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        user, suspension = _suspension_for(ser.validated_data)
        appeal = services.appeal(user, suspension, ser.validated_data["message"])
        return Response(AppealStatusSerializer(appeal).data, status=status.HTTP_201_CREATED)
