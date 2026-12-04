from rest_framework import serializers


class UsageReportSerializer(serializers.Serializer):
    date = serializers.DateField(help_text="The device's local date")
    seconds = serializers.IntegerField(min_value=0, max_value=86400, help_text="Running total for that day")


class UsageDaySerializer(serializers.Serializer):
    date = serializers.DateField()
    seconds = serializers.IntegerField()


class UsageSummarySerializer(serializers.Serializer):
    today_seconds = serializers.IntegerField()
    daily_average_seconds = serializers.IntegerField()
    total_seconds = serializers.IntegerField()
    days = UsageDaySerializer(many=True)
    daily_limit_minutes = serializers.IntegerField(allow_null=True)
    break_reminder_minutes = serializers.IntegerField(allow_null=True)


class PostIdsSerializer(serializers.Serializer):
    post_ids = serializers.ListField(child=serializers.UUIDField(), min_length=1, max_length=100)


class CommentIdsSerializer(serializers.Serializer):
    comment_ids = serializers.ListField(child=serializers.UUIDField(), min_length=1, max_length=100)


class RemovedSerializer(serializers.Serializer):
    removed = serializers.IntegerField()
