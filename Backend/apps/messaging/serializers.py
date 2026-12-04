from django.urls import reverse
from rest_framework import serializers

from apps.accounts.serializers import UserSummarySerializer
from apps.posts.selectors import get_visible_post_or_none

from .models import Attachment, Conversation, Membership, Message


class AttachmentSerializer(serializers.ModelSerializer):
    url = serializers.SerializerMethodField()

    class Meta:
        model = Attachment
        fields = (
            "id",
            "kind",
            "url",
            "original_name",
            "content_type",
            "size",
            "duration_seconds",
            "width",
            "height",
            "processing_status",
        )
        read_only_fields = fields

    def get_url(self, obj) -> str:
        # Served through an authenticated, member-only endpoint (never a public file URL).
        path = reverse("message-attachment-file", kwargs={"attachment_id": obj.pk})
        request = self.context.get("request")
        return request.build_absolute_uri(path) if request else path


UPLOAD_KINDS = [(Attachment.Kind.VOICE.value, "Voice note")]


class AttachmentUploadSerializer(serializers.Serializer):
    file = serializers.FileField()
    kind = serializers.ChoiceField(choices=UPLOAD_KINDS, required=False, help_text="Send 'voice' for voice notes.")
    duration_seconds = serializers.FloatField(required=False, min_value=0)


class ReplyPreviewSerializer(serializers.ModelSerializer):
    sender = UserSummarySerializer(read_only=True)
    body = serializers.SerializerMethodField()

    class Meta:
        model = Message
        fields = ("id", "sender", "kind", "body", "is_unsent")
        read_only_fields = fields

    def get_body(self, obj) -> str:
        return "" if obj.is_unsent else obj.body[:140]


class SharedPostPreviewSerializer(serializers.Serializer):
    id = serializers.UUIDField()
    kind = serializers.CharField()
    author = UserSummarySerializer()
    caption = serializers.CharField()
    thumbnail_url = serializers.CharField(allow_null=True)


class MessageReactionSerializer(serializers.Serializer):
    user_id = serializers.UUIDField()
    emoji = serializers.CharField()


class StoryReplyPreviewSerializer(serializers.Serializer):
    id = serializers.UUIDField(allow_null=True)
    is_available = serializers.BooleanField(help_text="false once the story expired, was deleted or you can't see it")
    media_type = serializers.CharField(allow_null=True)
    media_url = serializers.CharField(allow_null=True)
    author = UserSummarySerializer(allow_null=True)


class MessageSerializer(serializers.ModelSerializer):
    conversation_id = serializers.UUIDField(read_only=True)
    sender = UserSummarySerializer(read_only=True, allow_null=True)
    attachment = AttachmentSerializer(read_only=True, allow_null=True)
    reply_to = ReplyPreviewSerializer(read_only=True, allow_null=True)
    shared_post = serializers.SerializerMethodField()
    story = serializers.SerializerMethodField()
    reactions = serializers.SerializerMethodField()

    class Meta:
        model = Message
        fields = (
            "id",
            "conversation_id",
            "client_id",
            "sender",
            "kind",
            "body",
            "attachment",
            "shared_post",
            "story",
            "reply_to",
            "reactions",
            "is_unsent",
            "created_at",
        )
        read_only_fields = fields

    def get_story(self, obj) -> StoryReplyPreviewSerializer(allow_null=True):
        """For story replies: the story while the *viewer* can still see it; `is_available` false after."""
        if obj.kind != Message.Kind.STORY_REPLY:
            return None
        story = obj.story
        viewer = self.context.get("viewer") or self.context["request"].user
        available = False
        if story is not None:
            from apps.stories.selectors import visible_stories_for

            available = visible_stories_for(viewer).filter(pk=story.pk).exists()
        if not available:
            return {"id": None, "is_available": False, "media_type": None, "media_url": None, "author": None}
        url = story.media.url
        request = self.context.get("request")
        if request and not url.startswith("http"):
            url = request.build_absolute_uri(url)
        return {
            "id": story.pk,
            "is_available": True,
            "media_type": story.media_type,
            "media_url": url,
            "author": UserSummarySerializer(story.author, context=self.context).data,
        }

    def get_shared_post(self, obj) -> SharedPostPreviewSerializer(allow_null=True):
        """Shown only if the *viewer* can still see the post; otherwise null ('unavailable')."""
        if not obj.shared_post_id:
            return None
        viewer = self.context.get("viewer") or self.context["request"].user
        post = get_visible_post_or_none(viewer, obj.shared_post_id)
        if post is None:
            return None
        media = post.media.first()
        thumb = None
        if media:
            field = media.thumbnail or (media.file if media.media_type == "image" else None)
            if field:
                request = self.context.get("request")
                thumb = (
                    request.build_absolute_uri(field.url) if request and not field.url.startswith("http") else field.url
                )
        return {
            "id": post.pk,
            "kind": post.kind,
            "author": UserSummarySerializer(post.author, context=self.context).data,
            "caption": post.caption[:140],
            "thumbnail_url": thumb,
        }

    def get_reactions(self, obj) -> MessageReactionSerializer(many=True):
        return [{"user_id": r.user_id, "emoji": r.emoji} for r in obj.reactions.all()]


class MessageCreateSerializer(serializers.Serializer):
    body = serializers.CharField(max_length=4000, required=False, allow_blank=True, default="")
    attachment_id = serializers.UUIDField(required=False, allow_null=True)
    reply_to_id = serializers.UUIDField(required=False, allow_null=True)
    shared_post_id = serializers.UUIDField(required=False, allow_null=True)
    client_id = serializers.CharField(
        max_length=64,
        required=False,
        allow_blank=True,
        default="",
        help_text="Client-generated id (e.g. UUID). Retrying with the same id never duplicates the message.",
    )


class MemberSerializer(serializers.ModelSerializer):
    user = UserSummarySerializer(read_only=True)
    last_read_at = serializers.SerializerMethodField()

    class Meta:
        model = Membership
        fields = ("user", "role", "status", "last_read_at")
        read_only_fields = fields

    def get_last_read_at(self, obj) -> serializers.DateTimeField(allow_null=True):
        """Read receipts are mutual: hidden if either side turned them off."""
        viewer_prefs = self.context.get("viewer_receipts", True)
        prefs = getattr(obj.user, "settings", None)
        if not viewer_prefs or (prefs is not None and not prefs.read_receipts_enabled):
            return None
        if obj.user_id in self.context.get("restricted_by", ()):
            return None
        return obj.last_read_at


class ConversationSerializer(serializers.ModelSerializer):
    members = serializers.SerializerMethodField()
    unread_count = serializers.IntegerField(read_only=True, default=0)
    is_muted = serializers.SerializerMethodField()
    my_status = serializers.SerializerMethodField()
    my_role = serializers.SerializerMethodField()
    last_message = serializers.SerializerMethodField()

    class Meta:
        model = Conversation
        fields = (
            "id",
            "kind",
            "title",
            "members",
            "my_status",
            "my_role",
            "is_muted",
            "unread_count",
            "last_message",
            "last_message_at",
            "created_at",
        )
        read_only_fields = fields

    def _mine(self, obj):
        uid = self.context["request"].user.pk
        return next((m for m in obj.memberships.all() if m.user_id == uid), None)

    def get_members(self, obj) -> MemberSerializer(many=True):
        members = [m for m in obj.memberships.all() if m.status != Membership.Status.LEFT]
        return MemberSerializer(members, many=True, context=self.context).data

    def get_is_muted(self, obj) -> bool:
        mine = self._mine(obj)
        return bool(mine and mine.is_muted)

    def get_my_status(self, obj) -> str:
        mine = self._mine(obj)
        return mine.status if mine else "left"

    def get_my_role(self, obj) -> str:
        mine = self._mine(obj)
        return mine.role if mine else "member"

    def get_last_message(self, obj) -> MessageSerializer(allow_null=True):
        from .selectors import last_message

        preloaded = self.context.get("last_messages")
        if preloaded is not None and hasattr(obj, "last_message_id"):
            msg = preloaded.get(obj.last_message_id)  # list view: batch-loaded
        else:
            mine = self._mine(obj)
            msg = last_message(obj, mine) if mine else None
        return MessageSerializer(msg, context=self.context).data if msg else None


class DirectStartSerializer(serializers.Serializer):
    username = serializers.CharField()


class GroupCreateSerializer(serializers.Serializer):
    title = serializers.CharField(max_length=80)
    usernames = serializers.ListField(child=serializers.CharField(), min_length=2, max_length=63)


class GroupUpdateSerializer(serializers.Serializer):
    title = serializers.CharField(max_length=80)


class AddMembersSerializer(serializers.Serializer):
    usernames = serializers.ListField(child=serializers.CharField(), min_length=1, max_length=63)


class EmojiSerializer(serializers.Serializer):
    emoji = serializers.CharField(max_length=16)
