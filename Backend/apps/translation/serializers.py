from django.conf import settings
from rest_framework import serializers

from .models import Translation, TranslationFeedback

LANGUAGE_CODES = [code for code, _ in settings.LANGUAGES]


class TranslateRequestSerializer(serializers.Serializer):
    target_type = serializers.ChoiceField(choices=Translation.SourceType.choices)
    target_id = serializers.UUIDField()
    target_language = serializers.ChoiceField(
        choices=LANGUAGE_CODES, required=False, help_text="Defaults to your translation language setting."
    )
    source_language = serializers.ChoiceField(
        choices=LANGUAGE_CODES, required=False, help_text="Manual override if detection is wrong."
    )


class TranslationSerializer(serializers.ModelSerializer):
    original_text = serializers.CharField(read_only=True)
    is_machine_translation = serializers.SerializerMethodField()
    notice = serializers.SerializerMethodField()

    class Meta:
        model = Translation
        fields = (
            "id",
            "source_type",
            "source_id",
            "source_language",
            "target_language",
            "translated_text",
            "original_text",
            "provider",
            "is_machine_translation",
            "notice",
            "created_at",
        )
        read_only_fields = fields

    def get_is_machine_translation(self, obj) -> bool:
        return True

    def get_notice(self, obj) -> str:
        return "Machine translation. It may be inaccurate — tap to see the original."


class FeedbackSerializer(serializers.ModelSerializer):
    class Meta:
        model = TranslationFeedback
        fields = ("rating", "comment")


class LanguageSerializer(serializers.Serializer):
    code = serializers.CharField()
    name = serializers.CharField()
    rtl = serializers.BooleanField()
