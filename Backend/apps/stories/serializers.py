from rest_framework import serializers

from apps.accounts.serializers import UserSummarySerializer
from common.fields import MediaURLField

from .models import Story, StoryReaction, StoryView


class StorySerializer(serializers.ModelSerializer):
    author = UserSummarySerializer(read_only=True)
    media_url = MediaURLField(source="media")
    viewer_has_seen = serializers.SerializerMethodField()
    viewer_reaction = serializers.SerializerMethodField(help_text="Your own reaction, if any")
    is_own = serializers.SerializerMethodField()
    view_count = serializers.SerializerMethodField()

    class Meta:
        model = Story
        fields = (
            "id",
            "author",
            "media_url",
            "media_type",
            "caption",
            "alt_text",
            "audience",
            "allow_reactions",
            "allow_replies",
            "processing_status",
            "created_at",
            "expires_at",
            "viewer_has_seen",
            "viewer_reaction",
            "is_own",
            "view_count",
        )
        read_only_fields = fields

    def get_viewer_has_seen(self, obj) -> bool:
        return bool(getattr(obj, "viewer_has_seen", False))

    def get_viewer_reaction(self, obj) -> str | None:
        return getattr(obj, "viewer_reaction", None)

    def get_is_own(self, obj) -> bool:
        return obj.author_id == self.context["request"].user.pk

    def get_view_count(self, obj) -> int | None:
        # Only the author sees how many people viewed.
        return obj.view_count if self.get_is_own(obj) else None


class StoryCreateSerializer(serializers.Serializer):
    file = serializers.FileField()
    caption = serializers.CharField(max_length=500, required=False, allow_blank=True, default="")
    alt_text = serializers.CharField(max_length=500, required=False, allow_blank=True, default="")
    audience = serializers.ChoiceField(choices=Story.Audience.choices, default=Story.Audience.FOLLOWERS)
    allow_reactions = serializers.BooleanField(default=True)
    allow_replies = serializers.BooleanField(default=True)
    client_id = serializers.CharField(
        max_length=64,
        required=False,
        allow_blank=True,
        default="",
        help_text="Chosen by the app; the same id again returns what was made the first time",
    )


class StoryReplySerializer(serializers.Serializer):
    body = serializers.CharField(max_length=1000)
    client_id = serializers.CharField(max_length=64, required=False, allow_blank=True, default="")


class TrayEntrySerializer(serializers.Serializer):
    user = UserSummarySerializer()
    has_unseen = serializers.BooleanField()
    latest_at = serializers.DateTimeField()
    story_count = serializers.IntegerField()


class StoryViewerSerializer(serializers.ModelSerializer):
    user = UserSummarySerializer(source="viewer", read_only=True)
    reaction = serializers.CharField(allow_null=True, read_only=True)

    class Meta:
        model = StoryView
        fields = ("user", "viewed_at", "reaction")
        read_only_fields = fields


class ReactionSerializer(serializers.ModelSerializer):
    class Meta:
        model = StoryReaction
        fields = ("emoji", "created_at")
        read_only_fields = ("created_at",)
