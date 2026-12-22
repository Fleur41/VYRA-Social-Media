from rest_framework import serializers

from apps.accounts.serializers import UserSummarySerializer
from apps.posts.models import Post
from apps.posts.serializers import PostSerializer
from apps.tagging.serializers import TagInputSerializer

from .models import Audio


class AudioSerializer(serializers.ModelSerializer):
    creator = UserSummarySerializer(read_only=True)
    original_reel_id = serializers.UUIDField(read_only=True, allow_null=True)

    class Meta:
        model = Audio
        fields = (
            "id",
            "title",
            "creator",
            "original_reel_id",
            "duration_seconds",
            "allow_reuse",
            "allow_download",
            "is_original",
            "use_count",
            "created_at",
        )
        read_only_fields = fields


class ReelSerializer(PostSerializer):
    audio = serializers.SerializerMethodField()

    class Meta(PostSerializer.Meta):
        fields = PostSerializer.Meta.fields + ("audio",)
        read_only_fields = fields

    def get_audio(self, obj) -> AudioSerializer(allow_null=True):
        link = getattr(obj, "reel_audio", None)
        return AudioSerializer(link.audio, context=self.context).data if link else None


class ReelCreateSerializer(serializers.Serializer):
    media_id = serializers.UUIDField()
    caption = serializers.CharField(max_length=2200, required=False, allow_blank=True, default="")
    audio_id = serializers.UUIDField(required=False, allow_null=True)
    allow_audio_reuse = serializers.BooleanField(default=True)
    visibility = serializers.ChoiceField(choices=Post.Visibility.choices, default=Post.Visibility.PUBLIC)
    comments_enabled = serializers.BooleanField(default=True)
    allow_downloads = serializers.BooleanField(default=False)
    tags = TagInputSerializer(many=True, required=False, max_length=20, help_text="People to tag")
    client_id = serializers.CharField(
        max_length=64,
        required=False,
        allow_blank=True,
        default="",
        help_text="Chosen by the app; the same id again returns what was made the first time",
    )


class AudioUpdateSerializer(serializers.ModelSerializer):
    class Meta:
        model = Audio
        fields = ("title", "allow_reuse", "allow_download")
