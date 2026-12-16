from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


class Like(TimeStampedModel):
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="likes")
    post = models.ForeignKey("posts.Post", on_delete=models.CASCADE, related_name="likes")

    class Meta:
        constraints = [models.UniqueConstraint(fields=["user", "post"], name="unique_like")]
        indexes = [models.Index(fields=["post", "-created_at"])]


class Comment(TimeStampedModel):
    """Comments support one level of replies (reply.parent is a top-level comment)."""

    post = models.ForeignKey("posts.Post", on_delete=models.CASCADE, related_name="comments")
    author = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="comments")
    parent = models.ForeignKey("self", null=True, blank=True, on_delete=models.CASCADE, related_name="replies")
    body = models.TextField(max_length=1000)
    reply_count = models.PositiveIntegerField(default=0)
    like_count = models.PositiveIntegerField(default=0)
    edited_at = models.DateTimeField(null=True, blank=True)
    # Set when VYRA moderators remove the comment: hidden everywhere, kept for appeals (apps/moderation).
    removed_at = models.DateTimeField(null=True, blank=True)
    # The post's author restricted the commenter: only the commenter and the post's author see it,
    # and it isn't counted, until the post's author approves it.
    restricted = models.BooleanField(default=False)

    class Meta:
        indexes = [
            models.Index(fields=["post", "parent", "created_at"]),
        ]


class CommentLike(TimeStampedModel):
    """A heart on a comment, as on Instagram. Public only as a count; who liked isn't listed."""

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="comment_likes")
    comment = models.ForeignKey(Comment, on_delete=models.CASCADE, related_name="likes")

    class Meta:
        constraints = [models.UniqueConstraint(fields=["user", "comment"], name="unique_comment_like")]


class Bookmark(TimeStampedModel):
    """'Saved' posts — private to the user."""

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="bookmarks")
    post = models.ForeignKey("posts.Post", on_delete=models.CASCADE, related_name="bookmarks")

    class Meta:
        constraints = [models.UniqueConstraint(fields=["user", "post"], name="unique_bookmark")]
        indexes = [models.Index(fields=["user", "-created_at"])]


class PostHide(TimeStampedModel):
    """'Not interested' / hide this post from my feed."""

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="hidden_posts")
    post = models.ForeignKey("posts.Post", on_delete=models.CASCADE, related_name="hidden_by")

    class Meta:
        constraints = [models.UniqueConstraint(fields=["user", "post"], name="unique_post_hide")]
