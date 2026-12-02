from django.conf import settings
from rest_framework import serializers

from apps.accounts.serializers import UserSummarySerializer
from common.fields import MediaURLField

from .models import Post, PostMedia


class MediaSerializer(serializers.ModelSerializer):
    url = MediaURLField(source="file")
    thumbnail_url = MediaURLField(source="thumbnail")

    class Meta:
        model = PostMedia
        fields = (
            "id",
            "url",
            "thumbnail_url",
            "media_type",
            "alt_text",
            "position",
            "width",
            "height",
            "duration_seconds",
            "has_audio",
            "processing_status",
            "processing_error",
        )
        read_only_fields = fields


class MediaUploadSerializer(serializers.Serializer):
    file = serializers.FileField()
    alt_text = serializers.CharField(max_length=500, required=False, allow_blank=True, default="")


class OriginalPostSerializer(serializers.ModelSerializer):
    """The attributed original inside a repost."""

    author = UserSummarySerializer(read_only=True)
    media = MediaSerializer(many=True, read_only=True)

    class Meta:
        model = Post
        fields = ("id", "author", "caption", "media", "created_at")
        read_only_fields = fields


class PostSerializer(serializers.ModelSerializer):
    author = UserSummarySerializer(read_only=True)
    media = MediaSerializer(many=True, read_only=True)
    repost_of = OriginalPostSerializer(read_only=True, allow_null=True)
    hashtags = serializers.SerializerMethodField()
    viewer_has_liked = serializers.SerializerMethodField()
    viewer_has_saved = serializers.SerializerMethodField()
    is_own = serializers.SerializerMethodField()

    class Meta:
        model = Post
        fields = (
            "id",
            "kind",
            "author",
            "caption",
            "media",
            "repost_of",
            "hashtags",
            "visibility",
            "comments_enabled",
            "allow_downloads",
            "location_name",
            "is_archived",
            "like_count",
            "comment_count",
            "repost_count",
            "viewer_has_liked",
            "viewer_has_saved",
            "is_own",
            "edited_at",
            "created_at",
        )
        read_only_fields = fields

    def get_hashtags(self, obj) -> list[str]:
        from .services import extract_hashtags

        return extract_hashtags(obj.caption)

    def get_viewer_has_liked(self, obj) -> bool:
        return bool(getattr(obj, "viewer_has_liked", False))

    def get_viewer_has_saved(self, obj) -> bool:
        return bool(getattr(obj, "viewer_has_saved", False))

    def get_is_own(self, obj) -> bool:
        return obj.author_id == self.context["request"].user.pk


class PostCreateSerializer(serializers.ModelSerializer):
    media_ids = serializers.ListField(
        child=serializers.UUIDField(), required=False, default=list, max_length=settings.MAX_MEDIA_PER_POST
    )

    class Meta:
        model = Post
        fields = ("caption", "media_ids", "visibility", "comments_enabled", "allow_downloads", "location_name")


class PostUpdateSerializer(serializers.ModelSerializer):
    class Meta:
        model = Post
        fields = ("caption", "visibility", "comments_enabled", "allow_downloads", "location_name", "is_archived")


class RepostSerializer(serializers.Serializer):
    caption = serializers.CharField(max_length=2200, required=False, allow_blank=True, default="")
