from rest_framework import serializers

from .models import LegalDocument


class LegalDocumentSerializer(serializers.ModelSerializer):
    class Meta:
        model = LegalDocument
        fields = ("id", "kind", "version", "title", "url", "summary_of_changes", "requires_acceptance", "published_at")
        read_only_fields = fields


class MyLegalStatusSerializer(serializers.Serializer):
    acceptance_required = serializers.BooleanField(help_text="Show the accept screen before anything else")
    pending = LegalDocumentSerializer(many=True)
    current = LegalDocumentSerializer(many=True)


class AcceptSerializer(serializers.Serializer):
    document_ids = serializers.ListField(child=serializers.UUIDField(), min_length=1, max_length=10)
