from django.contrib.auth import get_user_model
from drf_spectacular.utils import extend_schema_field
from rest_framework import serializers

from apps.accounts.serializers import UserSummarySerializer

from . import services
from .models import Appeal, ModerationAction, Report

User = get_user_model()
REPORT_TARGET_TYPES = [c[0] for c in Report.TargetType.choices]
DECISIONS = services.DECISIONS


class ReportCreateSerializer(serializers.Serializer):
    target_type = serializers.ChoiceField(choices=REPORT_TARGET_TYPES)
    target_id = serializers.CharField(help_text="A UUID, or a username when target_type is 'user'")
    reason = serializers.ChoiceField(choices=Report.Reason.choices)
    details = serializers.CharField(max_length=1000, required=False, allow_blank=True, default="")


class ReportSerializer(serializers.ModelSerializer):
    """What a reporter sees about their own report."""

    class Meta:
        model = Report
        fields = ("id", "target_type", "target_id", "reason", "details", "status", "created_at")
        read_only_fields = fields


# --- staff ---------------------------------------------------------------------------


class ReportedUserSerializer(UserSummarySerializer):
    is_active = serializers.BooleanField(read_only=True)

    class Meta(UserSummarySerializer.Meta):
        fields = (*UserSummarySerializer.Meta.fields, "is_active")
        read_only_fields = fields


class QueueItemSerializer(serializers.ModelSerializer):
    reported_user = ReportedUserSerializer(read_only=True, allow_null=True)
    assigned_to = UserSummarySerializer(read_only=True, allow_null=True)
    open_reports_on_target = serializers.IntegerField(read_only=True)
    prior_actions_against_user = serializers.IntegerField(read_only=True)
    target_exists = serializers.SerializerMethodField()

    class Meta:
        model = Report
        fields = (
            "id",
            "target_type",
            "target_id",
            "reason",
            "details",
            "content_snapshot",
            "is_automatic",
            "status",
            "assigned_to",
            "reported_user",
            "open_reports_on_target",
            "prior_actions_against_user",
            "target_exists",
            "created_at",
            "resolved_at",
        )
        read_only_fields = fields

    def get_target_exists(self, obj) -> bool:
        return services.load(obj.target_type, obj.target_id) is not None


class ResolveSerializer(serializers.Serializer):
    decision = serializers.ChoiceField(choices=DECISIONS)
    note = serializers.CharField(max_length=500, required=False, allow_blank=True, default="")
    internal_note = serializers.CharField(max_length=1000, required=False, allow_blank=True, default="")
    suspend_days = serializers.IntegerField(
        min_value=1, max_value=365, required=False, allow_null=True, default=None, help_text="Empty = until lifted"
    )


class ActionSerializer(serializers.ModelSerializer):
    class Meta:
        model = ModerationAction
        fields = ("id", "kind", "target_type", "target_id", "reason", "note", "expires_at", "reversed_at", "created_at")
        read_only_fields = fields


class ResolveResultSerializer(serializers.Serializer):
    report = QueueItemSerializer()
    action = ActionSerializer(allow_null=True)


class StaffAppealSerializer(serializers.ModelSerializer):
    user = UserSummarySerializer(read_only=True)
    action = ActionSerializer(read_only=True)
    internal_note = serializers.CharField(source="action.internal_note", read_only=True)

    class Meta:
        model = Appeal
        fields = ("id", "user", "action", "internal_note", "message", "status", "decision_note", "created_at")
        read_only_fields = fields


APPEAL_DECISIONS = ["uphold", "overturn"]


class AppealDecisionSerializer(serializers.Serializer):
    decision = serializers.ChoiceField(choices=APPEAL_DECISIONS)
    note = serializers.CharField(max_length=500, required=False, allow_blank=True, default="")


# --- the affected person ---------------------------------------------------------------


class AppealStatusSerializer(serializers.ModelSerializer):
    class Meta:
        model = Appeal
        fields = ("status", "message", "decision_note", "created_at", "decided_at")
        read_only_fields = fields


class MyActionSerializer(ActionSerializer):
    """A decision about my account or content: never shows who reported it or internal notes."""

    content = serializers.SerializerMethodField()
    appeal = serializers.SerializerMethodField()
    can_appeal = serializers.SerializerMethodField()

    class Meta(ActionSerializer.Meta):
        fields = (*ActionSerializer.Meta.fields, "content", "appeal", "can_appeal")
        read_only_fields = fields

    def get_content(self, obj) -> str:
        return obj.report.content_snapshot if obj.report else ""

    @extend_schema_field(AppealStatusSerializer(allow_null=True))
    def get_appeal(self, obj):
        appeal = getattr(obj, "appeal", None)
        return AppealStatusSerializer(appeal).data if appeal else None

    def get_can_appeal(self, obj) -> bool:
        return services.can_appeal(obj)


class AppealCreateSerializer(serializers.Serializer):
    message = serializers.CharField(max_length=1000)


class SuspensionAccessSerializer(serializers.Serializer):
    """Either the token from the refused sign-in, or the login and password."""

    token = serializers.CharField(
        required=False, max_length=500, help_text="`suspension_token` from the `account_suspended` error"
    )
    login = serializers.CharField(required=False, help_text="Username or email")
    password = serializers.CharField(required=False, write_only=True, style={"input_type": "password"})

    def validate(self, attrs):
        if not attrs.get("token") and not (attrs.get("login") and attrs.get("password")):
            raise serializers.ValidationError("Send the token, or the login and password.")
        return attrs


class SuspensionAppealSerializer(SuspensionAccessSerializer):
    message = serializers.CharField(max_length=1000)


class SuspensionStatusSerializer(serializers.Serializer):
    suspended = serializers.BooleanField()
    action = MyActionSerializer(allow_null=True)
