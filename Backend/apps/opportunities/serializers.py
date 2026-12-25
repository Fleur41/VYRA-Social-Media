from urllib.parse import urlparse
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from drf_spectacular.utils import extend_schema_field
from rest_framework import serializers

from apps.accounts.serializers import UserSummarySerializer
from apps.communities.serializers import CommunitySummarySerializer
from common.tags import TagListField

from .models import Opportunity, OpportunityResponse, SavedOpportunity
from .safety import SAFETY_NOTICE


class ProvenanceSerializer(serializers.Serializer):
    organizer = UserSummarySerializer()
    organizer_joined_at = serializers.DateTimeField()
    organizer_verified = serializers.BooleanField()
    community = CommunitySummarySerializer(allow_null=True)
    external_domain = serializers.CharField(allow_null=True)


class OpportunitySerializer(serializers.ModelSerializer):
    provenance = serializers.SerializerMethodField()
    safety_notice = serializers.SerializerMethodField()
    viewer_saved = serializers.BooleanField(read_only=True, default=False)
    viewer_remind = serializers.BooleanField(read_only=True, default=False)
    viewer_responded = serializers.BooleanField(read_only=True, default=False)

    class Meta:
        model = Opportunity
        fields = (
            "id",
            "kind",
            "title",
            "description",
            "topics",
            "location_type",
            "location_text",
            "timezone",
            "starts_at",
            "ends_at",
            "apply_by",
            "is_paid",
            "compensation",
            "external_url",
            "accessibility_notes",
            "status",
            "removal_reason",
            "response_count",
            "save_count",
            "created_at",
            "updated_at",
            "provenance",
            "safety_notice",
            "viewer_saved",
            "viewer_remind",
            "viewer_responded",
        )
        read_only_fields = fields

    @extend_schema_field(ProvenanceSerializer)
    def get_provenance(self, obj):
        """Who is behind the listing, so people can judge it before responding."""
        return {
            "organizer": UserSummarySerializer(obj.organizer, context=self.context).data,
            "organizer_joined_at": obj.organizer.date_joined,
            "organizer_verified": obj.organizer.is_verified,
            "community": CommunitySummarySerializer(obj.community).data if obj.community else None,
            "external_domain": urlparse(obj.external_url).hostname if obj.external_url else None,
        }

    def get_safety_notice(self, obj) -> str:
        return SAFETY_NOTICE


class OpportunityWriteSerializer(serializers.ModelSerializer):
    topics = TagListField()
    community = serializers.SlugField(required=False, allow_null=True, write_only=True)

    class Meta:
        model = Opportunity
        fields = (
            "kind",
            "title",
            "description",
            "topics",
            "community",
            "location_type",
            "location_text",
            "timezone",
            "starts_at",
            "ends_at",
            "apply_by",
            "is_paid",
            "compensation",
            "external_url",
            "accessibility_notes",
        )

    def validate_timezone(self, value):
        try:
            ZoneInfo(value)
        except (ZoneInfoNotFoundError, ValueError):
            raise serializers.ValidationError("Use an IANA time zone such as 'Africa/Nairobi'.") from None
        return value

    def validate_external_url(self, value):
        if value and urlparse(value).scheme != "https":
            raise serializers.ValidationError("Links must use https.")
        return value

    def validate(self, attrs):
        merged = {**self._current(), **attrs}
        if merged.get("starts_at") and merged.get("ends_at") and merged["ends_at"] < merged["starts_at"]:
            raise serializers.ValidationError({"ends_at": ["The end can't be before the start."]})
        if merged.get("kind") in (Opportunity.Kind.EVENT, Opportunity.Kind.LEARNING) and not merged.get("starts_at"):
            raise serializers.ValidationError({"starts_at": ["Events need a start time."]})
        location_type = merged.get("location_type", Opportunity.LocationType.REMOTE)
        if location_type != Opportunity.LocationType.REMOTE and not merged.get("location_text"):
            raise serializers.ValidationError({"location_text": ["Say roughly where (a city or area)."]})
        if merged.get("compensation") and not merged.get("is_paid"):
            raise serializers.ValidationError({"is_paid": ["Mark the listing as paid if you describe compensation."]})
        return attrs

    def _current(self):
        if self.instance is None:
            return {}
        return {f: getattr(self.instance, f) for f in self.Meta.fields if f != "community"}


class SaveSerializer(serializers.Serializer):
    remind = serializers.BooleanField(default=False, help_text="Push a reminder before the deadline or start")


class SavedOpportunitySerializer(serializers.ModelSerializer):
    opportunity = OpportunitySerializer(read_only=True)
    saved_at = serializers.DateTimeField(source="created_at", read_only=True)

    class Meta:
        model = SavedOpportunity
        fields = ("opportunity", "remind", "saved_at")
        read_only_fields = fields

    def to_representation(self, instance):
        data = super().to_representation(instance)
        data["opportunity"]["viewer_saved"] = True
        data["opportunity"]["viewer_remind"] = instance.remind
        return data


class RespondSerializer(serializers.Serializer):
    message = serializers.CharField(max_length=1000, required=False, allow_blank=True, default="")


class OpportunityResponseSerializer(serializers.ModelSerializer):
    user = UserSummarySerializer(read_only=True)

    class Meta:
        model = OpportunityResponse
        fields = ("id", "user", "message", "status", "created_at")
        read_only_fields = fields


class MyResponseSerializer(serializers.ModelSerializer):
    opportunity = OpportunitySerializer(read_only=True)

    class Meta:
        model = OpportunityResponse
        fields = ("id", "opportunity", "message", "status", "created_at")
        read_only_fields = fields
