from drf_spectacular.utils import extend_schema_field
from rest_framework import serializers

from apps.accounts.serializers import UserSummarySerializer
from apps.social_graph.selectors import FOLLOW_STATES
from common.fields import absolute_media_url

from .models import Device, Notification
from .page_details import FOLLOW_VERBS


class NotificationSerializer(serializers.ModelSerializer):
    actor = UserSummarySerializer(read_only=True, allow_null=True, help_text="null for VYRA's own notifications")
    post_id = serializers.UUIDField(read_only=True, allow_null=True)
    comment_id = serializers.UUIDField(read_only=True, allow_null=True)
    story_id = serializers.UUIDField(read_only=True, allow_null=True)
    community_slug = serializers.SlugField(source="community.slug", read_only=True, allow_null=True, default=None)
    community_name = serializers.CharField(source="community.name", read_only=True, allow_null=True, default=None)
    community_post_id = serializers.UUIDField(read_only=True, allow_null=True)
    live_session_id = serializers.UUIDField(read_only=True, allow_null=True)
    opportunity_id = serializers.UUIDField(read_only=True, allow_null=True)
    mission_enrollment_id = serializers.UUIDField(read_only=True, allow_null=True)
    mission_title = serializers.CharField(
        source="mission_enrollment.template.title", read_only=True, allow_null=True, default=None
    )
    message = serializers.SerializerMethodField()
    post_thumbnail_url = serializers.SerializerMethodField(
        help_text="The post's picture, while you can still see the post; null otherwise"
    )
    follow_state = serializers.SerializerMethodField(
        help_text="For follow and follow_accepted: none, pending or following (for a Follow back button); else null"
    )

    class Meta:
        model = Notification
        fields = (
            "id",
            "verb",
            "message",
            "actor",
            "post_id",
            "comment_id",
            "story_id",
            "community_slug",
            "community_name",
            "community_post_id",
            "live_session_id",
            "opportunity_id",
            "mission_enrollment_id",
            "mission_title",
            "is_read",
            "created_at",
            "post_thumbnail_url",
            "follow_state",
        )
        read_only_fields = fields

    def get_post_thumbnail_url(self, obj) -> str | None:
        thumbnails = self.context.get("thumbnails")
        if thumbnails is None or not obj.post_id:
            return None
        return absolute_media_url(self.context.get("request"), thumbnails.get(obj.post_id))

    @extend_schema_field(serializers.ChoiceField(choices=FOLLOW_STATES, allow_null=True))
    def get_follow_state(self, obj):
        states = self.context.get("follow_states")
        if states is None or obj.verb not in FOLLOW_VERBS or not obj.actor_id:
            return None
        return states.get(obj.actor_id, "none")

    def get_message(self, obj) -> str:
        # Default English text; the app renders localized strings from `verb`.
        return obj.get_verb_display()


class UnreadCountSerializer(serializers.Serializer):
    unread = serializers.IntegerField()


class DeviceSerializer(serializers.ModelSerializer):
    token = serializers.CharField(max_length=512, write_only=True)

    class Meta:
        model = Device
        fields = ("id", "token", "platform", "app_version", "locale", "created_at", "last_seen_at")
        read_only_fields = ("id", "created_at", "last_seen_at")
