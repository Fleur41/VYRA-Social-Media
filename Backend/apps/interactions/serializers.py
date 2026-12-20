from drf_spectacular.utils import extend_schema_field
from rest_framework import serializers

from apps.accounts.serializers import UserSummarySerializer
from apps.tagging.serializers import MentionSerializer, visible_mentions

from .models import Comment


class CommentSerializer(serializers.ModelSerializer):
    author = UserSummarySerializer(read_only=True)
    parent_id = serializers.UUIDField(read_only=True, allow_null=True)
    post_id = serializers.UUIDField(read_only=True)
    can_delete = serializers.SerializerMethodField()
    viewer_has_liked = serializers.SerializerMethodField()
    mentions = serializers.SerializerMethodField()
    needs_approval = serializers.SerializerMethodField(
        help_text="Post author only: from someone you restricted, visible only to them and you until approved"
    )

    reply_count = serializers.SerializerMethodField()
    pending_reply_count = serializers.SerializerMethodField(
        help_text="Post author only: replies waiting for your approval, not in reply_count"
    )

    class Meta:
        model = Comment
        fields = (
            "id",
            "post_id",
            "parent_id",
            "author",
            "body",
            "mentions",
            "reply_count",
            "pending_reply_count",
            "like_count",
            "viewer_has_liked",
            "edited_at",
            "created_at",
            "can_delete",
            "needs_approval",
        )
        read_only_fields = fields

    @extend_schema_field(MentionSerializer(many=True))
    def get_mentions(self, obj):
        return MentionSerializer(visible_mentions(obj, self.context), many=True).data

    def get_needs_approval(self, obj) -> bool:
        # Never tell the commenter: restricting is silent.
        return obj.restricted and obj.post.author_id == self.context["request"].user.pk

    def _hidden_replies(self, obj):
        # Lists annotate it; a comment just written has none.
        return getattr(obj, "hidden_replies", 0)

    def get_reply_count(self, obj) -> int:
        # A restricted person's own hidden replies count for them: without them the thread would give it away.
        if obj.post.author_id == self.context["request"].user.pk:
            return obj.reply_count
        return obj.reply_count + self._hidden_replies(obj)

    def get_pending_reply_count(self, obj) -> int:
        return self._hidden_replies(obj) if obj.post.author_id == self.context["request"].user.pk else 0

    def get_viewer_has_liked(self, obj) -> bool:
        # Lists annotate it; a comment just written or edited asks.
        liked = getattr(obj, "viewer_has_liked", None)
        if liked is None:
            liked = obj.likes.filter(user_id=self.context["request"].user.pk).exists()
        return liked

    def get_can_delete(self, obj) -> bool:
        uid = self.context["request"].user.pk
        return obj.author_id == uid or obj.post.author_id == uid


class CommentCreateSerializer(serializers.Serializer):
    body = serializers.CharField(max_length=1000, trim_whitespace=True)
    parent_id = serializers.UUIDField(required=False, allow_null=True)


class CommentUpdateSerializer(serializers.Serializer):
    body = serializers.CharField(max_length=1000, trim_whitespace=True)


class LikeStateSerializer(serializers.Serializer):
    liked = serializers.BooleanField()
    like_count = serializers.IntegerField()


class LikerSerializer(serializers.Serializer):
    user = UserSummarySerializer()
    liked_at = serializers.DateTimeField(source="created_at")
