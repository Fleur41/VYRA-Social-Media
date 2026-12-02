import uuid

from django.contrib.auth import get_user_model
from rest_framework import serializers

from apps.interactions.models import Comment
from apps.posts.selectors import get_visible_post_or_none
from apps.social_graph.selectors import has_blocked

from .models import Report

User = get_user_model()
REPORT_TARGET_TYPES = ["post", "comment", "user"]


class ReportCreateSerializer(serializers.Serializer):
    target_type = serializers.ChoiceField(choices=REPORT_TARGET_TYPES)
    target_id = serializers.CharField()
    reason = serializers.ChoiceField(choices=Report.Reason.choices)
    details = serializers.CharField(max_length=1000, required=False, allow_blank=True, default="")

    def validate(self, attrs):
        viewer = self.context["request"].user
        kind, target_id = attrs["target_type"], attrs["target_id"]
        target = None
        if kind == "user":
            target = User.objects.filter(username__iexact=target_id, is_active=True).first()
            # Hide accounts that blocked the reporter (don't leak existence).
            if target and has_blocked(target, viewer):
                target = None
        else:
            try:
                uuid.UUID(target_id)
            except ValueError:
                raise serializers.ValidationError({"target_id": ["Target not found."]}) from None
            if kind == "post":
                target = get_visible_post_or_none(viewer, target_id)
            else:
                comment = Comment.objects.filter(pk=target_id).first()
                if comment and get_visible_post_or_none(viewer, comment.post_id):
                    target = comment
        if target is None:
            raise serializers.ValidationError({"target_id": ["Target not found."]})
        attrs["target"] = target
        return attrs


class ReportSerializer(serializers.ModelSerializer):
    class Meta:
        model = Report
        fields = ("id", "reason", "details", "status", "created_at")
        read_only_fields = fields
