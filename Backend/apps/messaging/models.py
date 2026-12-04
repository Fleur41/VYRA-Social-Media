import uuid

from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


def attachment_upload_to(instance, filename):
    ext = filename.rsplit(".", 1)[-1].lower() if "." in filename else "bin"
    return f"messages/{instance.uploader_id}/{uuid.uuid4().hex}.{ext}"


class Conversation(TimeStampedModel):
    class Kind(models.TextChoices):
        DIRECT = "direct", "Direct"
        GROUP = "group", "Group"

    kind = models.CharField(max_length=10, choices=Kind.choices)
    title = models.CharField(max_length=80, blank=True)  # groups only
    created_by = models.ForeignKey(settings.AUTH_USER_MODEL, null=True, on_delete=models.SET_NULL, related_name="+")
    # Sorted "<uuid>:<uuid>" for direct chats -> one conversation per pair.
    direct_key = models.CharField(max_length=80, null=True, blank=True, unique=True)
    last_message_at = models.DateTimeField(null=True, blank=True, db_index=True)


class Membership(TimeStampedModel):
    class Role(models.TextChoices):
        ADMIN = "admin", "Admin"
        MEMBER = "member", "Member"

    class Status(models.TextChoices):
        ACTIVE = "active", "Active"
        REQUEST = "request", "Message request"  # recipient hasn't accepted yet
        LEFT = "left", "Left"

    conversation = models.ForeignKey(Conversation, on_delete=models.CASCADE, related_name="memberships")
    user = models.ForeignKey(
        settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="conversation_memberships"
    )
    role = models.CharField(max_length=10, choices=Role.choices, default=Role.MEMBER)
    status = models.CharField(max_length=10, choices=Status.choices, default=Status.ACTIVE)
    is_muted = models.BooleanField(default=False)
    last_read_at = models.DateTimeField(null=True, blank=True)
    # Messages before this moment are hidden for this member ("clear chat").
    cleared_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["conversation", "user"], name="unique_membership")]
        indexes = [models.Index(fields=["user", "status"])]


class Attachment(TimeStampedModel):
    """Uploaded before sending (like post media); private to the conversation."""

    class Kind(models.TextChoices):
        IMAGE = "image", "Image"
        VIDEO = "video", "Video"
        FILE = "file", "File"
        VOICE = "voice", "Voice note"

    uploader = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="message_attachments")
    file = models.FileField(upload_to=attachment_upload_to)
    kind = models.CharField(max_length=10, choices=Kind.choices)
    original_name = models.CharField(max_length=200, blank=True)
    content_type = models.CharField(max_length=100, blank=True)
    size = models.PositiveBigIntegerField(default=0)
    duration_seconds = models.FloatField(null=True, blank=True)  # voice notes / video
    width = models.PositiveIntegerField(null=True, blank=True)
    height = models.PositiveIntegerField(null=True, blank=True)
    # Videos are transcoded by a worker (metadata dropped) before anyone but the uploader can open them.
    processing_status = models.CharField(
        max_length=10,
        choices=[("pending", "Pending"), ("ready", "Ready"), ("failed", "Failed")],
        default="ready",
    )


class Message(TimeStampedModel):
    class Kind(models.TextChoices):
        TEXT = "text", "Text"
        ATTACHMENT = "attachment", "Attachment"
        POST_SHARE = "post_share", "Shared post"
        STORY_REPLY = "story_reply", "Story reply"
        SYSTEM = "system", "System"  # "X added Y", "X left"

    conversation = models.ForeignKey(Conversation, on_delete=models.CASCADE, related_name="messages")
    sender = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, on_delete=models.SET_NULL, related_name="messages_sent"
    )
    kind = models.CharField(max_length=12, choices=Kind.choices, default=Kind.TEXT)
    body = models.TextField(max_length=4000, blank=True)
    attachment = models.OneToOneField(
        Attachment, null=True, blank=True, on_delete=models.SET_NULL, related_name="message"
    )
    shared_post = models.ForeignKey("posts.Post", null=True, blank=True, on_delete=models.SET_NULL, related_name="+")
    # The story this message replies to (stories.services.reply); the link outlives the story as "unavailable".
    story = models.ForeignKey("stories.Story", null=True, blank=True, on_delete=models.SET_NULL, related_name="+")
    reply_to = models.ForeignKey("self", null=True, blank=True, on_delete=models.SET_NULL, related_name="replies")
    # Client-generated id: retries with the same id never create duplicates.
    client_id = models.CharField(max_length=64, blank=True)
    is_unsent = models.BooleanField(default=False)
    edited_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        indexes = [models.Index(fields=["conversation", "-created_at"])]
        constraints = [
            models.UniqueConstraint(
                fields=["sender", "client_id"], condition=~models.Q(client_id=""), name="unique_message_client_id"
            )
        ]


class MessageReaction(models.Model):
    message = models.ForeignKey(Message, on_delete=models.CASCADE, related_name="reactions")
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="+")
    emoji = models.CharField(max_length=16)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["message", "user"], name="unique_message_reaction")]

    def __str__(self):
        return f"{self.user_id} {self.emoji}"


class MessageHide(models.Model):
    """'Delete for me'."""

    message = models.ForeignKey(Message, on_delete=models.CASCADE, related_name="hidden_for")
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="+")

    class Meta:
        constraints = [models.UniqueConstraint(fields=["message", "user"], name="unique_message_hide")]

    def __str__(self):
        return f"hidden {self.message_id} for {self.user_id}"
