from rest_framework import serializers

from .models import MissionEnrollment, MissionStep, MissionTemplate, PointsEntry, StepProgress


class ResourceSerializer(serializers.Serializer):
    title = serializers.CharField()
    url = serializers.URLField()


class MissionStepSerializer(serializers.ModelSerializer):
    resources = ResourceSerializer(many=True, read_only=True)
    completes_automatically = serializers.SerializerMethodField()

    class Meta:
        model = MissionStep
        fields = (
            "id",
            "position",
            "title",
            "description",
            "kind",
            "target_count",
            "resources",
            "completes_automatically",
        )
        read_only_fields = fields

    def get_completes_automatically(self, obj) -> bool:
        return obj.kind != MissionStep.Kind.MANUAL


class MissionTemplateSerializer(serializers.ModelSerializer):
    steps = MissionStepSerializer(many=True, read_only=True)

    class Meta:
        model = MissionTemplate
        fields = (
            "slug",
            "title",
            "summary",
            "goal",
            "category",
            "duration_days",
            "interest_tags",
            "reward_badge",
            "reward_points",
            "steps",
        )
        read_only_fields = fields


class MissionSummarySerializer(serializers.ModelSerializer):
    step_count = serializers.IntegerField(source="steps.count", read_only=True)

    class Meta:
        model = MissionTemplate
        fields = (
            "slug",
            "title",
            "summary",
            "category",
            "duration_days",
            "reward_badge",
            "reward_points",
            "step_count",
        )
        read_only_fields = fields


class SuggestedMissionSerializer(MissionSummarySerializer):
    matched_interests = serializers.SerializerMethodField()

    class Meta(MissionSummarySerializer.Meta):
        fields = (*MissionSummarySerializer.Meta.fields, "matched_interests")
        read_only_fields = fields

    def get_matched_interests(self, obj) -> list[str]:
        return self.context.get("reasons", {}).get(obj.pk, [])


class SuggestionsSerializer(serializers.Serializer):
    personalized = serializers.BooleanField(help_text="False when personalization is off or no interests are set.")
    explanation = serializers.CharField()
    results = SuggestedMissionSerializer(many=True)


class StepProgressSerializer(serializers.ModelSerializer):
    step = MissionStepSerializer(read_only=True)

    class Meta:
        model = StepProgress
        fields = ("step", "count", "completed_at")
        read_only_fields = fields


class EnrollmentSerializer(serializers.ModelSerializer):
    mission = MissionSummarySerializer(source="template", read_only=True)
    progress = serializers.SerializerMethodField()
    percent_complete = serializers.SerializerMethodField()
    next_step = serializers.SerializerMethodField()
    is_overdue = serializers.SerializerMethodField()

    class Meta:
        model = MissionEnrollment
        fields = (
            "id",
            "mission",
            "status",
            "percent_complete",
            "next_step",
            "progress",
            "created_at",
            "due_at",
            "is_overdue",
            "completed_at",
            "reminders_enabled",
            "reminder_hour_utc",
        )
        read_only_fields = fields

    def _rows(self, obj):
        return sorted(obj.progress.all(), key=lambda p: p.step.position)

    def get_progress(self, obj) -> StepProgressSerializer(many=True):
        return StepProgressSerializer(self._rows(obj), many=True).data

    def get_percent_complete(self, obj) -> int:
        rows = self._rows(obj)
        return round(100 * sum(1 for r in rows if r.completed_at) / len(rows)) if rows else 0

    def get_next_step(self, obj) -> MissionStepSerializer(allow_null=True):
        nxt = next((r.step for r in self._rows(obj) if not r.completed_at), None)
        return MissionStepSerializer(nxt).data if nxt else None

    def get_is_overdue(self, obj) -> bool:
        from django.utils import timezone

        return obj.status == MissionEnrollment.Status.ACTIVE and obj.due_at < timezone.now()


class JoinSerializer(serializers.Serializer):
    reminders_enabled = serializers.BooleanField(default=False)
    reminder_hour_utc = serializers.IntegerField(min_value=0, max_value=23, default=18)


class ReminderUpdateSerializer(serializers.Serializer):
    reminders_enabled = serializers.BooleanField(required=False)
    reminder_hour_utc = serializers.IntegerField(min_value=0, max_value=23, required=False)


class PointsEntrySerializer(serializers.ModelSerializer):
    mission_slug = serializers.SlugField(source="template.slug", read_only=True)
    mission_title = serializers.CharField(source="template.title", read_only=True)

    class Meta:
        model = PointsEntry
        fields = ("id", "reason", "points", "mission_slug", "mission_title", "created_at")
        read_only_fields = fields


class PointsSerializer(serializers.Serializer):
    total = serializers.IntegerField(help_text="All points earned. No cash value and not spendable yet")
    recent = PointsEntrySerializer(many=True, help_text="Latest 50 entries, newest first")
