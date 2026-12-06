from rest_framework import serializers

from .models import AuriAction, AuriMessage, AuriSession


class AuriSessionSerializer(serializers.ModelSerializer):
    class Meta:
        model = AuriSession
        fields = ("id", "title", "last_message_at", "created_at")
        read_only_fields = ("id", "last_message_at", "created_at")


class AuriActionSerializer(serializers.ModelSerializer):
    kind_label = serializers.CharField(source="get_kind_display", read_only=True)

    class Meta:
        model = AuriAction
        fields = ("id", "kind", "kind_label", "payload", "status", "result", "error", "expires_at", "created_at")
        read_only_fields = fields


class AuriMessageSerializer(serializers.ModelSerializer):
    actions = AuriActionSerializer(many=True, read_only=True)

    class Meta:
        model = AuriMessage
        fields = ("id", "role", "content", "status", "feedback", "actions", "created_at")
        read_only_fields = fields


class SendSerializer(serializers.Serializer):
    content = serializers.CharField(max_length=4000, trim_whitespace=True)


class TurnSerializer(serializers.Serializer):
    user_message = AuriMessageSerializer()
    assistant_message = AuriMessageSerializer()


class AuriFeedbackSerializer(serializers.Serializer):
    rating = serializers.ChoiceField(choices=AuriMessage.Feedback.choices)
    note = serializers.CharField(max_length=500, required=False, allow_blank=True, default="")


class ActionEditSerializer(serializers.Serializer):
    caption = serializers.CharField(max_length=2200, required=False)
    visibility = serializers.CharField(required=False)
    body = serializers.CharField(max_length=1000, required=False, allow_blank=True)
    message = serializers.CharField(max_length=1000, required=False, allow_blank=True)


class UsageSerializer(serializers.Serializer):
    requests_used = serializers.IntegerField()
    requests_limit = serializers.IntegerField()
    tokens_used = serializers.IntegerField()
    tokens_limit = serializers.IntegerField()
    resets_at = serializers.DateTimeField()


class StatusSerializer(serializers.Serializer):
    available = serializers.BooleanField(help_text="False when AI is not configured on the server.")
    enabled_for_you = serializers.BooleanField()
    age_restricted = serializers.BooleanField(help_text="True when AURI_MIN_AGE keeps AURI off for this account.")
    provider = serializers.CharField(allow_null=True)
    model = serializers.CharField(allow_null=True)
    usage = UsageSerializer()
    save_history = serializers.BooleanField()
    personalization_enabled = serializers.BooleanField()


class ContextSerializer(serializers.Serializer):
    context = serializers.CharField(help_text="Exactly what AURI is told about you.")
    never_used = serializers.ListField(child=serializers.CharField())


class CaptionRequestSerializer(serializers.Serializer):
    description = serializers.CharField(max_length=1000)
    tone = serializers.ChoiceField(
        choices=["friendly", "professional", "funny", "inspiring", "minimal"], default="friendly"
    )
    language = serializers.CharField(max_length=10, default="en")


class AltTextRequestSerializer(serializers.Serializer):
    media_id = serializers.UUIDField(help_text="One of your own uploaded photos or videos (its thumbnail is used)")
    language = serializers.CharField(max_length=10, default="en")
    note = serializers.CharField(max_length=300, required=False, allow_blank=True, default="")


class AltTextResultSerializer(serializers.Serializer):
    alt_text = serializers.CharField()
    media_id = serializers.UUIDField()
    ai_generated = serializers.BooleanField()


class CaptionResultSerializer(serializers.Serializer):
    captions = serializers.ListField(child=serializers.CharField())
    hashtags = serializers.ListField(child=serializers.CharField())


class IdeasRequestSerializer(serializers.Serializer):
    topic = serializers.CharField(max_length=300)
    days = serializers.IntegerField(min_value=1, max_value=14, default=7)
    language = serializers.CharField(max_length=10, default="en")


class IdeaSerializer(serializers.Serializer):
    day = serializers.IntegerField()
    title = serializers.CharField()
    description = serializers.CharField()
    format = serializers.CharField()


class IdeasResultSerializer(serializers.Serializer):
    ideas = IdeaSerializer(many=True)


class WhySerializer(serializers.Serializer):
    reasons = serializers.ListField(child=serializers.CharField())
    controls = serializers.ListField(child=serializers.CharField())
    personalization_enabled = serializers.BooleanField()
