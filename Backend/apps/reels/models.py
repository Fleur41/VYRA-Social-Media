import uuid

from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


def audio_upload_to(instance, filename):
    return f"audio/{instance.creator_id}/{uuid.uuid4().hex}.m4a"


class Audio(TimeStampedModel):
    """
    A sound used in reels. Every reel with an audio track creates an "original
    audio" owned by its creator; other reels can reuse it with attribution.
    """

    title = models.CharField(max_length=120)
    creator = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="audios")
    original_reel = models.OneToOneField(
        "posts.Post", null=True, blank=True, on_delete=models.SET_NULL, related_name="original_audio"
    )
    file = models.FileField(upload_to=audio_upload_to, blank=True)
    duration_seconds = models.FloatField(null=True, blank=True)
    # Creator's choices. Reuse in other reels / audio-only download.
    allow_reuse = models.BooleanField(default=True)
    allow_download = models.BooleanField(default=False)
    # Licensed/third-party music would set this False: VYRA has no right to export it.
    is_original = models.BooleanField(default=True)
    use_count = models.PositiveIntegerField(default=0)

    def __str__(self):
        return self.title


class ReelAudio(models.Model):
    """Which audio a reel uses (the original or a reused sound)."""

    reel = models.OneToOneField("posts.Post", on_delete=models.CASCADE, related_name="reel_audio")
    audio = models.ForeignKey(Audio, on_delete=models.CASCADE, related_name="reel_links")
    created_at = models.DateTimeField(auto_now_add=True)

    def __str__(self):
        return f"{self.reel_id} → {self.audio_id}"
