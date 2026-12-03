from rest_framework import serializers

from apps.accounts.serializers import UserSummarySerializer
from apps.communities.serializers import CommunitySerializer
from apps.posts.serializers import PostSerializer
from apps.reels.serializers import ReelSerializer
from common.fields import absolute_media_url

from .models import Topic


class HashtagResultSerializer(serializers.Serializer):
    name = serializers.CharField()
    post_count = serializers.IntegerField(help_text="Public posts with this tag")


class TrendingHashtagSerializer(serializers.Serializer):
    name = serializers.CharField()
    post_count = serializers.IntegerField(help_text="Public posts with this tag, all time")
    recent_post_count = serializers.IntegerField(help_text="Public posts in the trending window")
    account_count = serializers.IntegerField(help_text="Different accounts using it in the trending window")
    cover_url = serializers.SerializerMethodField(help_text="Thumbnail of a popular post you can see; may be null")

    def get_cover_url(self, obj) -> str | None:
        media = self.context.get("covers", {}).get(obj["name"])
        if media is None:
            return None
        return absolute_media_url(self.context.get("request"), media.thumbnail or media.file)


class TopicSerializer(serializers.ModelSerializer):
    class Meta:
        model = Topic
        fields = ("slug", "name")
        read_only_fields = fields


class ExplorePostSerializer(PostSerializer):
    reason = serializers.SerializerMethodField(help_text='Why this is shown, e.g. "Trending now"')

    class Meta(PostSerializer.Meta):
        fields = PostSerializer.Meta.fields + ("reason",)
        read_only_fields = fields

    def get_reason(self, obj) -> str:
        return self.context.get("reasons", {}).get(obj.pk, "")


class ExploreReelSerializer(ReelSerializer):
    reason = serializers.SerializerMethodField(help_text="Why this is shown")

    class Meta(ReelSerializer.Meta):
        fields = ReelSerializer.Meta.fields + ("reason",)
        read_only_fields = fields

    def get_reason(self, obj) -> str:
        return self.context.get("reasons", {}).get(obj.pk, "")


class SearchTopSerializer(serializers.Serializer):
    """The first screen of results: a few of each kind. Use the typed endpoints for more."""

    query = serializers.CharField()
    users = UserSummarySerializer(many=True)
    hashtags = HashtagResultSerializer(many=True)
    communities = CommunitySerializer(many=True)
    posts = PostSerializer(many=True)
