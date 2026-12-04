from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


class Follow(TimeStampedModel):
    """A follow edge. Private accounts receive a PENDING request first."""

    class Status(models.TextChoices):
        PENDING = "pending", "Pending"
        ACCEPTED = "accepted", "Accepted"

    follower = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="following_edges")
    following = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="follower_edges")
    status = models.CharField(max_length=10, choices=Status.choices, default=Status.ACCEPTED)

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["follower", "following"], name="unique_follow"),
            models.CheckConstraint(condition=~models.Q(follower=models.F("following")), name="no_self_follow"),
        ]
        indexes = [
            models.Index(fields=["following", "status", "-created_at"]),
            models.Index(fields=["follower", "status", "-created_at"]),
        ]


class Block(TimeStampedModel):
    blocker = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="blocks_made")
    blocked = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="blocks_received")

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["blocker", "blocked"], name="unique_block"),
            models.CheckConstraint(condition=~models.Q(blocker=models.F("blocked")), name="no_self_block"),
        ]


class Mute(TimeStampedModel):
    """Hide someone's content from your feed without them knowing."""

    muter = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="mutes_made")
    muted = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="mutes_received")

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["muter", "muted"], name="unique_mute"),
            models.CheckConstraint(condition=~models.Q(muter=models.F("muted")), name="no_self_mute"),
        ]


class Restrict(TimeStampedModel):
    """
    Quietly limit someone without blocking them: their new comments on your posts are seen
    only by them (until you approve one), their messages land in your requests, they don't
    see when you've read their messages, and they can't mention or tag you. They aren't told.
    """

    restrictor = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="restricts_made")
    restricted = models.ForeignKey(
        settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="restricts_received"
    )

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["restrictor", "restricted"], name="unique_restrict"),
            models.CheckConstraint(condition=~models.Q(restrictor=models.F("restricted")), name="no_self_restrict"),
        ]


class CloseFriend(TimeStampedModel):
    owner = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="close_friends_edges")
    friend = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="close_friend_of_edges")

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["owner", "friend"], name="unique_close_friend"),
            models.CheckConstraint(condition=~models.Q(owner=models.F("friend")), name="no_self_close_friend"),
        ]


class StoryHide(TimeStampedModel):
    """
    "Hide your story from": `hidden` doesn't see `owner`'s stories, highlights or story-only
    content, even as a follower or close friend. They aren't told; the stories just aren't there.
    """

    owner = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="story_hides_made")
    hidden = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="story_hides_received")

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["owner", "hidden"], name="unique_story_hide"),
            models.CheckConstraint(condition=~models.Q(owner=models.F("hidden")), name="no_self_story_hide"),
        ]

    def __str__(self):
        return f"{self.owner_id} hides stories from {self.hidden_id}"
