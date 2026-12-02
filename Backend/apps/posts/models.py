import uuid

from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


def media_upload_to(instance, filename):
    ext = filename.rsplit(".", 1)[-1].lower() if "." in filename else "bin"
    return f"posts/{instance.owner_id}/{uuid.uuid4().hex}.{ext}"


class Hashtag(models.Model):
    name = models.CharField(max_length=100, unique=True)  # stored lowercase, without '#'
    created_at = models.DateTimeField(auto_now_add=True)

    def __str__(self):
        return f"#{self.name}"


class Post(TimeStampedModel):
    class Visibility(models.TextChoices):
        PUBLIC = "public", "Public"  # still limited to followers if the author is private
        FOLLOWERS = "followers", "Followers"
        CLOSE_FRIENDS = "close_friends", "Close friends"

    author = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="posts")
    caption = models.TextField(max_length=2200, blank=True)
    visibility = models.CharField(max_length=20, choices=Visibility.choices, default=Visibility.PUBLIC)
    comments_enabled = models.BooleanField(default=True)
    # Creator controls whether viewers may download the media (Phase 3 download flow).
    allow_downloads = models.BooleanField(default=False)
    location_name = models.CharField(max_length=80, blank=True)
    repost_of = models.ForeignKey("self", null=True, blank=True, on_delete=models.CASCADE, related_name="reposts")
    hashtags = models.ManyToManyField(Hashtag, blank=True, related_name="posts")
    is_archived = models.BooleanField(default=False)
    edited_at = models.DateTimeField(null=True, blank=True)

    # Denormalised counters, updated atomically with F() in services.
    like_count = models.PositiveIntegerField(default=0)
    comment_count = models.PositiveIntegerField(default=0)
    repost_count = models.PositiveIntegerField(default=0)

    class Meta:
        indexes = [
            models.Index(fields=["author", "-created_at"]),
            models.Index(fields=["is_archived", "-created_at"]),
        ]
        constraints = [
            models.UniqueConstraint(
                fields=["author", "repost_of"],
                condition=models.Q(repost_of__isnull=False),
                name="unique_repost_per_user",
            ),
        ]

    def __str__(self):
        return f"Post({self.id}) by {self.author_id}"


class PostMedia(TimeStampedModel):
    """
    Media is uploaded first (owner set, post null), then attached when the post
    is created. Unattached uploads are cleaned up by a periodic task.
    """

    class MediaType(models.TextChoices):
        IMAGE = "image", "Image"
        VIDEO = "video", "Video"

    owner = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="uploaded_media")
    post = models.ForeignKey(Post, null=True, blank=True, on_delete=models.CASCADE, related_name="media")
    file = models.FileField(upload_to=media_upload_to)
    media_type = models.CharField(max_length=10, choices=MediaType.choices)
    alt_text = models.CharField(max_length=500, blank=True)
    position = models.PositiveSmallIntegerField(default=0)
    width = models.PositiveIntegerField(null=True, blank=True)
    height = models.PositiveIntegerField(null=True, blank=True)

    class Meta:
        ordering = ("position", "created_at")
        indexes = [models.Index(fields=["owner", "post"])]
