from rest_framework import serializers

from apps.accounts.serializers import UserSummarySerializer

from .models import Device, Notification


class NotificationSerializer(serializers.ModelSerializer):
    actor = UserSummarySerializer(read_only=True)
    post_id = serializers.UUIDField(read_only=True, allow_null=True)
    comment_id = serializers.UUIDField(read_only=True, allow_null=True)
    message = serializers.SerializerMethodField()

    class Meta:
        model = Notification
        fields = ("id", "verb", "message", "actor", "post_id", "comment_id", "is_read", "created_at")
        read_only_fields = fields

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
