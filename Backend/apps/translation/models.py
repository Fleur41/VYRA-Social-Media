from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


class Translation(TimeStampedModel):
    """
    Cached machine translation of user content. The original is never modified;
    a changed source text has a new hash, so stale translations are never served.
    """

    class SourceType(models.TextChoices):
        POST_CAPTION = "post", "Post caption"
        COMMENT = "comment", "Comment"
        # Private: only on explicit tap by a conversation member; cache removed on unsend/delete.
        MESSAGE = "message", "Direct message"

    source_type = models.CharField(max_length=20, choices=SourceType.choices)
    source_id = models.UUIDField()
    source_hash = models.CharField(max_length=64)  # sha256 of the original text
    source_language = models.CharField(max_length=16)
    target_language = models.CharField(max_length=16)
    translated_text = models.TextField()
    provider = models.CharField(max_length=40)
    model_version = models.CharField(max_length=60, blank=True)

    class Meta:
        constraints = [
            models.UniqueConstraint(
                fields=["source_type", "source_id", "source_hash", "target_language", "provider"],
                name="unique_cached_translation",
            )
        ]
        indexes = [models.Index(fields=["source_type", "source_id"])]


class TranslationFeedback(TimeStampedModel):
    class Rating(models.TextChoices):
        GOOD = "good", "Good"
        BAD = "bad", "Poor translation"
        OFFENSIVE = "offensive", "Offensive or harmful"

    translation = models.ForeignKey(Translation, on_delete=models.CASCADE, related_name="feedback")
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="translation_feedback")
    rating = models.CharField(max_length=20, choices=Rating.choices)
    comment = models.CharField(max_length=500, blank=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["translation", "user"], name="unique_translation_feedback")]
