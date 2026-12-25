"""
Live session metadata. Video is carried by the configured media server (SFU);
Django stores who is live, who may watch, host decisions and the chat.
Lives are not recorded; chat is deleted LIVE_CHAT_RETENTION_DAYS after the end.
"""

from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


class LiveSession(TimeStampedModel):
    class Audience(models.TextChoices):
        PUBLIC = "public", "Everyone"  # followers only if the host's account is private
        FOLLOWERS = "followers", "Followers"
        COMMUNITY = "community", "Community members"

    class Status(models.TextChoices):
        SCHEDULED = "scheduled", "Scheduled"
        LIVE = "live", "Live"
        ENDED = "ended", "Ended"

    class EndReason(models.TextChoices):
        HOST = "host", "Ended by the host"
        MODERATOR = "moderator", "Ended by VYRA moderators"
        TIMEOUT = "timeout", "Reached the time limit"
        NOT_STARTED = "not_started", "Never started"

    host = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="live_sessions")
    title = models.CharField(max_length=100)
    audience = models.CharField(max_length=10, choices=Audience.choices, default=Audience.PUBLIC)
    community = models.ForeignKey(
        "communities.Community", null=True, blank=True, on_delete=models.CASCADE, related_name="live_sessions"
    )
    status = models.CharField(max_length=10, choices=Status.choices, default=Status.SCHEDULED, db_index=True)
    scheduled_for = models.DateTimeField(null=True, blank=True)
    host_reminded_at = models.DateTimeField(null=True, blank=True)
    started_at = models.DateTimeField(null=True, blank=True)
    ended_at = models.DateTimeField(null=True, blank=True)
    end_reason = models.CharField(max_length=12, choices=EndReason.choices, blank=True)
    room_name = models.CharField(max_length=64, unique=True)
    provider = models.CharField(max_length=20, blank=True)
    chat_enabled = models.BooleanField(default=True)
    viewer_count = models.PositiveIntegerField(default=0)  # watching now
    peak_viewers = models.PositiveIntegerField(default=0)

    class Meta:
        constraints = [
            models.UniqueConstraint(
                fields=["host"], condition=models.Q(status="live"), name="one_live_session_per_host"
            )
        ]
        indexes = [models.Index(fields=["status", "-created_at"])]

    def __str__(self):
        return f"{self.title} ({self.status})"


class LiveViewer(TimeStampedModel):
    session = models.ForeignKey(LiveSession, on_delete=models.CASCADE, related_name="viewers")
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="live_views")
    left_at = models.DateTimeField(null=True, blank=True)
    is_removed = models.BooleanField(default=False)  # removed by the host: can't rejoin this live

    class Meta:
        constraints = [models.UniqueConstraint(fields=["session", "user"], name="unique_live_viewer")]


class LiveReminder(TimeStampedModel):
    """Someone who wants to be told before a planned live, and when it starts. Deleted when it ends."""

    session = models.ForeignKey(LiveSession, on_delete=models.CASCADE, related_name="reminders")
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="live_reminders")
    reminded_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["session", "user"], name="unique_live_reminder")]


class LiveComment(TimeStampedModel):
    session = models.ForeignKey(LiveSession, on_delete=models.CASCADE, related_name="comments")
    author = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="live_comments")
    body = models.CharField(max_length=300)
    removed_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        indexes = [models.Index(fields=["session", "created_at"])]
