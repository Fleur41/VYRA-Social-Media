from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


class Source(models.TextChoices):
    FEED = "feed", "Home"
    REELS = "reels", "Reels"
    EXPLORE = "explore", "Explore"
    PROFILE = "profile", "Profile"
    SEARCH = "search", "Search"
    HASHTAG = "hashtag", "Hashtag"
    SHARED = "shared", "Shared with them"
    OTHER = "other", "Other"


class PostView(TimeStampedModel):
    """
    Someone saw a post (once per person: Post.view_count counts distinct accounts). Kept for
    VIEW_RETENTION_DAYS so feeds can sink posts you've already seen and the author can see
    where views came from; the count itself stays. Who viewed is never shown to anyone.
    """

    post = models.ForeignKey("posts.Post", on_delete=models.CASCADE, related_name="views")
    viewer = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="post_views")
    source = models.CharField(max_length=10, choices=Source.choices, default=Source.OTHER)
    last_viewed_at = models.DateTimeField(db_index=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["post", "viewer"], name="unique_post_view")]
        indexes = [models.Index(fields=["viewer", "-last_viewed_at"])]


class PostShare(TimeStampedModel):
    """A share of a post: sent in a VYRA chat, or handed to the phone's share sheet."""

    class Channel(models.TextChoices):
        MESSAGE = "message", "Sent in a VYRA chat"
        EXTERNAL = "external", "Shared outside VYRA"
        COPY_LINK = "copy_link", "Copied the link"

    post = models.ForeignKey("posts.Post", on_delete=models.CASCADE, related_name="shares")
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="post_shares")
    channel = models.CharField(max_length=10, choices=Channel.choices)

    class Meta:
        # One share per person, post and channel: sending the same post to ten chats counts once.
        constraints = [models.UniqueConstraint(fields=["post", "user", "channel"], name="unique_post_share")]
