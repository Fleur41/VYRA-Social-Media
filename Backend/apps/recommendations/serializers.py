from rest_framework import serializers

from apps.posts.serializers import PostSerializer
from apps.reels.serializers import ReelSerializer


class RankedPostSerializer(PostSerializer):
    reason = serializers.SerializerMethodField(help_text='Why this is shown, e.g. "From an account you follow"')

    class Meta(PostSerializer.Meta):
        fields = PostSerializer.Meta.fields + ("reason",)
        read_only_fields = fields

    def get_reason(self, obj) -> str:
        return self.context.get("reasons", {}).get(obj.pk, "")


class RankedReelSerializer(ReelSerializer):
    reason = serializers.SerializerMethodField(help_text="Why this is shown")

    class Meta(ReelSerializer.Meta):
        fields = ReelSerializer.Meta.fields + ("reason",)
        read_only_fields = fields

    def get_reason(self, obj) -> str:
        return self.context.get("reasons", {}).get(obj.pk, "")


class RecommendationSummarySerializer(serializers.Serializer):
    personalization_enabled = serializers.BooleanField()
    interests = serializers.ListField(child=serializers.CharField())
    home_feed_order = serializers.CharField()
    recommendations_reset_at = serializers.DateTimeField(allow_null=True)
    activity_considered_since = serializers.DateTimeField(allow_null=True)
    accounts_with_activity = serializers.IntegerField()
    not_interested_count = serializers.IntegerField()
    never_used = serializers.ListField(child=serializers.CharField())


class ResetSerializer(serializers.Serializer):
    clear_interests = serializers.BooleanField(default=False)
    clear_not_interested = serializers.BooleanField(default=False, help_text="Also undo every 'Not interested'")
