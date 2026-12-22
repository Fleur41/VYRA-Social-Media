import uuid
from datetime import timedelta

from django.conf import settings
from django.db import models
from django.utils import timezone

from common.models import TimeStampedModel

STORY_LIFETIME = timedelta(hours=24)


def story_upload_to(instance, filename):
    ext = filename.rsplit(".", 1)[-1].lower() if "." in filename else "bin"
    return f"stories/{instance.author_id}/{uuid.uuid4().hex}.{ext}"


def default_expiry():
    return timezone.now() + STORY_LIFETIME


class Story(TimeStampedModel):
    class Audience(models.TextChoices):
        FOLLOWERS = "followers", "Followers"  # everyone if the account is public
        CLOSE_FRIENDS = "close_friends", "Close friends"

    class MediaType(models.TextChoices):
        IMAGE = "image", "Image"
        VIDEO = "video", "Video"

    class ProcessingStatus(models.TextChoices):
        PENDING = "pending", "Pending"  # video waiting for the worker; only the author sees it
        READY = "ready", "Ready"
        FAILED = "failed", "Failed"

    author = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="stories")
    media = models.FileField(upload_to=story_upload_to)
    media_type = models.CharField(max_length=10, choices=MediaType.choices)
    caption = models.CharField(max_length=500, blank=True)
    alt_text = models.CharField(max_length=500, blank=True)
    audience = models.CharField(max_length=20, choices=Audience.choices, default=Audience.FOLLOWERS)
    allow_reactions = models.BooleanField(default=True)
    allow_replies = models.BooleanField(default=True)  # replies arrive as direct messages
    removed_at = models.DateTimeField(null=True, blank=True)
    processing_status = models.CharField(
        max_length=10, choices=ProcessingStatus.choices, default=ProcessingStatus.READY
    )  # removed by VYRA moderators (reversible on appeal)
    expires_at = models.DateTimeField(default=default_expiry, db_index=True)
    view_count = models.PositiveIntegerField(default=0)
    # As on Post: the same story sent again never makes a second one.
    client_id = models.CharField(max_length=64, blank=True)

    class Meta:
        indexes = [models.Index(fields=["author", "expires_at"])]
        constraints = [
            models.UniqueConstraint(
                fields=["author", "client_id"], condition=~models.Q(client_id=""), name="unique_story_client_id"
            )
        ]
        verbose_name_plural = "stories"

    @property
    def is_expired(self):
        return self.expires_at <= timezone.now()


class StoryView(models.Model):
    story = models.ForeignKey(Story, on_delete=models.CASCADE, related_name="views")
    viewer = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="story_views")
    viewed_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["story", "viewer"], name="unique_story_view")]

    def __str__(self):
        return f"{self.viewer_id} viewed {self.story_id}"


class StoryReaction(models.Model):
    story = models.ForeignKey(Story, on_delete=models.CASCADE, related_name="reactions")
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="story_reactions")
    emoji = models.CharField(max_length=16)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["story", "user"], name="unique_story_reaction")]

    def __str__(self):
        return f"{self.user_id} {self.emoji} {self.story_id}"
