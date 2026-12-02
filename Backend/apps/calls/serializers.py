from rest_framework import serializers

from apps.accounts.serializers import UserSummarySerializer

from .models import CallParticipant, CallSession


class CallParticipantSerializer(serializers.ModelSerializer):
    user = UserSummarySerializer(read_only=True)

    class Meta:
        model = CallParticipant
        fields = ("user", "state", "joined_at", "left_at")
        read_only_fields = fields


class CallSerializer(serializers.ModelSerializer):
    conversation_id = serializers.UUIDField(read_only=True)
    initiator = UserSummarySerializer(read_only=True, allow_null=True)
    participants = CallParticipantSerializer(many=True, read_only=True)
    duration_seconds = serializers.SerializerMethodField()

    class Meta:
        model = CallSession
        fields = (
            "id",
            "conversation_id",
            "kind",
            "status",
            "initiator",
            "participants",
            "created_at",
            "answered_at",
            "ended_at",
            "duration_seconds",
        )
        read_only_fields = fields

    def get_duration_seconds(self, obj) -> int | None:
        if obj.answered_at and obj.ended_at:
            return int((obj.ended_at - obj.answered_at).total_seconds())
        return None


class CallStartSerializer(serializers.Serializer):
    kind = serializers.ChoiceField(choices=CallSession.Kind.choices)


class IceServerSerializer(serializers.Serializer):
    urls = serializers.ListField(child=serializers.CharField())
    username = serializers.CharField(required=False)
    credential = serializers.CharField(required=False)


class IceConfigSerializer(serializers.Serializer):
    ice_servers = IceServerSerializer(many=True)
    turn_configured = serializers.BooleanField()
    ttl_seconds = serializers.IntegerField(allow_null=True)
