from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


class DownloadEvent(TimeStampedModel):
    """Audit trail of authorized downloads (abuse monitoring, creator analytics)."""

    class Kind(models.TextChoices):
        MEDIA = "media", "Video/image"
        AUDIO = "audio", "Audio only"

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="downloads")
    kind = models.CharField(max_length=10, choices=Kind.choices)
    post = models.ForeignKey("posts.Post", null=True, blank=True, on_delete=models.SET_NULL, related_name="+")
    audio = models.ForeignKey("reels.Audio", null=True, blank=True, on_delete=models.SET_NULL, related_name="+")

    class Meta:
        indexes = [models.Index(fields=["user", "-created_at"])]
