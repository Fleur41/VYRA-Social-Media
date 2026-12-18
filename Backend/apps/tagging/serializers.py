from rest_framework import serializers

from apps.accounts.serializers import UserSummarySerializer
from common.fields import absolute_media_url

from .models import PostTag


class MentionSerializer(serializers.Serializer):
    """A linked @mention: the app turns '@username' in the text into a link to this account."""

    id = serializers.UUIDField(source="user_id")
    username = serializers.CharField(source="user.username")


class PostTagSerializer(serializers.ModelSerializer):
    user = UserSummarySerializer(read_only=True)
    media_id = serializers.UUIDField(read_only=True, allow_null=True)

    class Meta:
        model = PostTag
        fields = ("user", "media_id", "x", "y")
        read_only_fields = fields


class PostTagDetailSerializer(PostTagSerializer):
    """For the post's author and the tagged person: includes approval status."""

    class Meta(PostTagSerializer.Meta):
        fields = PostTagSerializer.Meta.fields + ("id", "status", "created_at")
        read_only_fields = fields


class PendingTagSerializer(PostTagDetailSerializer):
    post_id = serializers.UUIDField(read_only=True)
    tagged_by = UserSummarySerializer(read_only=True)
    post_thumbnail_url = serializers.SerializerMethodField(help_text="null for a post without a picture")

    class Meta(PostTagDetailSerializer.Meta):
        fields = PostTagDetailSerializer.Meta.fields + ("post_id", "tagged_by", "post_thumbnail_url")
        read_only_fields = fields

    def get_post_thumbnail_url(self, obj) -> str | None:
        return absolute_media_url(self.context.get("request"), self.context.get("thumbnails", {}).get(obj.post_id))


class TagInputSerializer(serializers.Serializer):
    username = serializers.CharField(max_length=31)
    media_id = serializers.UUIDField(required=False, allow_null=True, help_text="Which photo; omit for the post")
    x = serializers.FloatField(required=False, allow_null=True, min_value=0, max_value=1)
    y = serializers.FloatField(required=False, allow_null=True, min_value=0, max_value=1)


class SetTagsSerializer(serializers.Serializer):
    tags = TagInputSerializer(many=True, max_length=20)


def visible_mentions(obj, context):
    """Linked mentions on a post/comment, minus accounts the viewer has blocked or that are gone."""
    blocked = _blocked(context)
    return [m for m in obj.mentions.all() if m.user.is_active and m.user_id not in blocked]


def visible_tags(post, context):
    blocked = _blocked(context)
    return [
        t
        for t in post.tags.all()
        if t.status == PostTag.Status.APPROVED and t.user.is_active and t.user_id not in blocked
    ]


def _blocked(context):
    """Blocked ids, looked up once per response and shared by every item."""
    if "_blocked_ids" not in context:
        from apps.social_graph.selectors import blocked_user_ids

        request = context.get("request")
        context["_blocked_ids"] = blocked_user_ids(request.user) if request else set()
    return context["_blocked_ids"]
