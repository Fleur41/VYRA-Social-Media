from django.conf import settings
from django.core.validators import MaxValueValidator, MinValueValidator
from django.db import models

from common.models import TimeStampedModel


class Mention(TimeStampedModel):
    """
    An @username in a caption or comment that VYRA linked and (maybe) notified. Rows exist
    only for mentions the person allows (UserSettings.allow_mentions_from) of people who can
    see the post; any other @text stays plain text. Exactly one of post / comment is set.
    """

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="mentions_received")
    author = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="+")
    post = models.ForeignKey("posts.Post", null=True, blank=True, on_delete=models.CASCADE, related_name="mentions")
    comment = models.ForeignKey(
        "interactions.Comment", null=True, blank=True, on_delete=models.CASCADE, related_name="mentions"
    )

    class Meta:
        constraints = [
            models.CheckConstraint(
                condition=models.Q(post__isnull=False, comment__isnull=True)
                | models.Q(post__isnull=True, comment__isnull=False),
                name="mention_post_xor_comment",
            ),
            models.UniqueConstraint(fields=["user", "post"], name="unique_post_mention"),
            models.UniqueConstraint(fields=["user", "comment"], name="unique_comment_mention"),
        ]


class PostTag(TimeStampedModel):
    """A person tagged in a post, optionally at a point (x, y in 0-1) on one of its photos."""

    class Status(models.TextChoices):
        PENDING = "pending", "Waiting for their approval"
        APPROVED = "approved", "Shown"
        REMOVED = "removed", "Removed by the tagged person"  # kept so they can't be re-tagged

    post = models.ForeignKey("posts.Post", on_delete=models.CASCADE, related_name="tags")
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="post_tags")
    tagged_by = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="+")
    media = models.ForeignKey("posts.PostMedia", null=True, blank=True, on_delete=models.SET_NULL, related_name="+")
    x = models.FloatField(null=True, blank=True, validators=[MinValueValidator(0), MaxValueValidator(1)])
    y = models.FloatField(null=True, blank=True, validators=[MinValueValidator(0), MaxValueValidator(1)])
    status = models.CharField(max_length=10, choices=Status.choices, default=Status.APPROVED, db_index=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["post", "user"], name="unique_post_tag")]
        indexes = [models.Index(fields=["user", "status", "-created_at"])]
