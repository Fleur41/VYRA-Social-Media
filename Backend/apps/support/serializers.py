from rest_framework import serializers

from common.fields import MediaURLField

from .models import ProblemReport


class ProblemReportSerializer(serializers.ModelSerializer):
    screenshot_url = MediaURLField(source="screenshot")

    class Meta:
        model = ProblemReport
        fields = (
            "id",
            "category",
            "description",
            "screenshot_url",
            "app_version",
            "device_model",
            "os_version",
            "status",
            "reply",
            "created_at",
            "closed_at",
        )
        read_only_fields = fields


class ProblemReportCreateSerializer(serializers.Serializer):
    category = serializers.ChoiceField(choices=ProblemReport.Category.choices)
    description = serializers.CharField(min_length=10, max_length=2000)
    screenshot = serializers.ImageField(required=False)
    app_version = serializers.CharField(max_length=40, required=False, allow_blank=True, default="")
    device_model = serializers.CharField(max_length=80, required=False, allow_blank=True, default="")
    os_version = serializers.CharField(max_length=40, required=False, allow_blank=True, default="")
