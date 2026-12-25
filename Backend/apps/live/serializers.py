from django.conf import settings
from django.utils import timezone
from drf_spectacular.utils import extend_schema_field
from rest_framework import serializers

from apps.accounts.serializers import UserSummarySerializer
from apps.communities.serializers import CommunitySummarySerializer

from .models import LiveComment, LiveSession, LiveViewer


class RecordingNoticeSerializer(serializers.Serializer):
    recorded = serializers.BooleanField()
    chat_retention_days = serializers.IntegerField()
    notice = serializers.CharField()


def recording_notice():
    days = settings.LIVE_CHAT_RETENTION_DAYS
    return {
        "recorded": False,
        "chat_retention_days": days,
        "notice": f"Lives on VYRA aren't recorded. Chat is kept for {days} days after the live ends, then deleted.",
    }


class LiveSessionSerializer(serializers.ModelSerializer):
    host = UserSummarySerializer(read_only=True)
    community = CommunitySummarySerializer(read_only=True, allow_null=True)
    recording = serializers.SerializerMethodField()
    viewer_remind = serializers.SerializerMethodField()

    class Meta:
        model = LiveSession
        fields = (
            "id",
            "host",
            "title",
            "audience",
            "community",
            "status",
            "scheduled_for",
            "started_at",
            "ended_at",
            "end_reason",
            "chat_enabled",
            "viewer_count",
            "peak_viewers",
            "recording",
            "viewer_remind",
            "created_at",
        )
        read_only_fields = fields

    @extend_schema_field(RecordingNoticeSerializer)
    def get_recording(self, obj):
        return recording_notice()

    def get_viewer_remind(self, obj) -> bool:
        """Whether the viewer asked to be reminded; false in socket events, which go to everyone alike."""
        return getattr(obj, "viewer_remind", False)


def _still_to_come(value):
    if value is not None and value <= timezone.now():
        raise serializers.ValidationError("Choose a time that's still to come.")
    return value


class LiveCreateSerializer(serializers.ModelSerializer):
    community = serializers.SlugField(required=False, allow_null=True)

    class Meta:
        model = LiveSession
        fields = ("title", "audience", "community", "scheduled_for", "chat_enabled")

    def validate_scheduled_for(self, value):
        return _still_to_come(value)


class LiveUpdateSerializer(serializers.ModelSerializer):
    class Meta:
        model = LiveSession
        fields = ("title", "chat_enabled", "scheduled_for")
        extra_kwargs = {"scheduled_for": {"allow_null": False}}

    def validate_scheduled_for(self, value):
        return _still_to_come(value)


class JoinCredentialsSerializer(serializers.Serializer):
    url = serializers.CharField()
    token = serializers.CharField()
    expires_in = serializers.IntegerField()


class LiveJoinSerializer(serializers.Serializer):
    """The session plus short-lived credentials for the media server."""

    session = LiveSessionSerializer()
    credentials = JoinCredentialsSerializer()


class LiveViewerSerializer(serializers.ModelSerializer):
    user = UserSummarySerializer(read_only=True)
    joined_at = serializers.DateTimeField(source="created_at", read_only=True)

    class Meta:
        model = LiveViewer
        fields = ("user", "joined_at")
        read_only_fields = fields


class LiveCommentSerializer(serializers.ModelSerializer):
    author = UserSummarySerializer(read_only=True)
    session_id = serializers.UUIDField(read_only=True)

    class Meta:
        model = LiveComment
        fields = ("id", "session_id", "author", "body", "created_at")
        read_only_fields = fields


class LiveCommentWriteSerializer(serializers.Serializer):
    body = serializers.CharField(max_length=300)

    def validate_body(self, value):
        if not value.strip():
            raise serializers.ValidationError("Write something first.")
        return value.strip()
