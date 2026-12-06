from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


class AuriSession(TimeStampedModel):
    """One AURI conversation. Users can rename, clear or delete it."""

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="auri_sessions")
    title = models.CharField(max_length=80, blank=True)
    last_message_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        indexes = [models.Index(fields=["user", "-updated_at"])]


class AuriMessage(TimeStampedModel):
    class Role(models.TextChoices):
        USER = "user", "User"
        ASSISTANT = "assistant", "AURI"

    class Status(models.TextChoices):
        COMPLETE = "complete", "Complete"
        STREAMING = "streaming", "Streaming"
        STOPPED = "stopped", "Stopped by user"
        TRUNCATED = "truncated", "Cut off (length limit)"
        REFUSED = "refused", "Declined"
        FAILED = "failed", "Failed"

    class Feedback(models.TextChoices):
        UP = "up", "Helpful"
        DOWN = "down", "Not helpful"
        REPORT = "report", "Reported as harmful"

    session = models.ForeignKey(AuriSession, on_delete=models.CASCADE, related_name="messages")
    role = models.CharField(max_length=10, choices=Role.choices)
    content = models.TextField(blank=True)
    status = models.CharField(max_length=10, choices=Status.choices, default=Status.COMPLETE)
    feedback = models.CharField(max_length=10, choices=Feedback.choices, blank=True)
    feedback_note = models.CharField(max_length=500, blank=True)
    # Audit metadata (no prompt text is logged anywhere else).
    provider = models.CharField(max_length=30, blank=True)
    model = models.CharField(max_length=60, blank=True)
    input_tokens = models.PositiveIntegerField(default=0)
    output_tokens = models.PositiveIntegerField(default=0)
    request_id = models.CharField(max_length=100, blank=True)

    class Meta:
        ordering = ("created_at",)
        indexes = [models.Index(fields=["session", "created_at"])]


class AuriAction(TimeStampedModel):
    """
    Something AURI drafted that changes the world (post, message, follow, mission).
    Nothing happens until the user confirms; confirmation runs the normal service
    with the user's own permissions, and only then is it reported as done.
    """

    class Kind(models.TextChoices):
        CREATE_POST = "create_post", "Publish a post"
        SEND_MESSAGE = "send_message", "Send a message"
        FOLLOW_USER = "follow_user", "Follow an account"
        JOIN_MISSION = "join_mission", "Start a mission"
        JOIN_COMMUNITY = "join_community", "Join a community"
        RESPOND_OPPORTUNITY = "respond_opportunity", "Respond to an opportunity"
        SHARE_POST = "share_post", "Share a post in a message"

    class Status(models.TextChoices):
        PROPOSED = "proposed", "Waiting for confirmation"
        CONFIRMED = "confirmed", "Done"
        CANCELLED = "cancelled", "Cancelled"
        EXPIRED = "expired", "Expired"
        FAILED = "failed", "Failed"

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="auri_actions")
    session = models.ForeignKey(AuriSession, null=True, blank=True, on_delete=models.SET_NULL, related_name="actions")
    message = models.ForeignKey(AuriMessage, null=True, blank=True, on_delete=models.SET_NULL, related_name="actions")
    kind = models.CharField(max_length=20, choices=Kind.choices)
    payload = models.JSONField(default=dict)
    status = models.CharField(max_length=10, choices=Status.choices, default=Status.PROPOSED, db_index=True)
    result = models.JSONField(default=dict, blank=True)  # e.g. {"post_id": ...} once confirmed
    error = models.CharField(max_length=255, blank=True)
    expires_at = models.DateTimeField()
    decided_at = models.DateTimeField(null=True, blank=True)


class AuriUsageDay(models.Model):
    """Per-user daily counters for quotas and cost tracking."""

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="auri_usage")
    day = models.DateField()
    requests = models.PositiveIntegerField(default=0)
    input_tokens = models.PositiveBigIntegerField(default=0)
    output_tokens = models.PositiveBigIntegerField(default=0)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["user", "day"], name="unique_auri_usage_day")]
        indexes = [models.Index(fields=["day"])]

    def __str__(self):
        return f"{self.user_id} {self.day}: {self.requests}"
