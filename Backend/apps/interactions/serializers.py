from rest_framework import serializers

from apps.accounts.serializers import UserSummarySerializer

from .models import Comment


class CommentSerializer(serializers.ModelSerializer):
    author = UserSummarySerializer(read_only=True)
    parent_id = serializers.UUIDField(read_only=True, allow_null=True)
    post_id = serializers.UUIDField(read_only=True)
    can_delete = serializers.SerializerMethodField()

    class Meta:
        model = Comment
        fields = (
            "id",
            "post_id",
            "parent_id",
            "author",
            "body",
            "reply_count",
            "edited_at",
            "created_at",
            "can_delete",
        )
        read_only_fields = fields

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
