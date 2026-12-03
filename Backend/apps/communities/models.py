"""
Interest-based communities. Anyone can find a community; public ones can be
read by anyone and joined instantly, private ones are joined by request and
their posts are members-only. Members run their own moderation (roles, bans,
removals) and every moderator action is written to a community mod log.
See docs/ARCHITECTURE.md (ADR-021).
"""

from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


class Community(TimeStampedModel):
    class Visibility(models.TextChoices):
        PUBLIC = "public", "Public"  # anyone can read and join
        PRIVATE = "private", "Private"  # anyone can find it; join by request; posts members-only

    slug = models.SlugField(max_length=50, unique=True)
    name = models.CharField(max_length=60)
    description = models.CharField(max_length=500, blank=True)
    rules = models.TextField(max_length=2000, blank=True)
    topics = models.JSONField(default=list, blank=True)  # up to 5 lowercase tags, used for discovery
    visibility = models.CharField(max_length=10, choices=Visibility.choices, default=Visibility.PUBLIC)
    created_by = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, on_delete=models.SET_NULL, related_name="communities_created"
    )
    member_count = models.PositiveIntegerField(default=0)
    # Platform moderation: a suspended community is hidden from everyone but staff.
    is_suspended = models.BooleanField(default=False)

    class Meta:
        verbose_name_plural = "communities"
        indexes = [models.Index(fields=["is_suspended", "-created_at"])]

    def __str__(self):
        return self.slug


class Membership(TimeStampedModel):
    class Role(models.TextChoices):
        OWNER = "owner", "Owner"
        ADMIN = "admin", "Admin"
        MODERATOR = "moderator", "Moderator"
        MEMBER = "member", "Member"

    class Status(models.TextChoices):
        ACTIVE = "active", "Member"
        PENDING = "pending", "Requested to join"
        BANNED = "banned", "Banned"

    RANK = {Role.OWNER: 3, Role.ADMIN: 2, Role.MODERATOR: 1, Role.MEMBER: 0}

    community = models.ForeignKey(Community, on_delete=models.CASCADE, related_name="memberships")
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="community_memberships")
    role = models.CharField(max_length=10, choices=Role.choices, default=Role.MEMBER)
    status = models.CharField(max_length=10, choices=Status.choices, default=Status.ACTIVE)
    ban_reason = models.CharField(max_length=200, blank=True)

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["community", "user"], name="unique_community_membership"),
            models.UniqueConstraint(
                fields=["community"], condition=models.Q(role="owner"), name="one_owner_per_community"
            ),
        ]
        indexes = [models.Index(fields=["community", "status", "role"])]

    @property
    def rank(self):
        return self.RANK[self.role] if self.status == self.Status.ACTIVE else -1

    def __str__(self):
        return f"{self.user_id} in {self.community_id}: {self.role}/{self.status}"


class RemovableContent(TimeStampedModel):
    """Shared moderation fields: removal hides content but keeps it for review and appeals."""

    removed_at = models.DateTimeField(null=True, blank=True)
    removed_by = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.SET_NULL, related_name="+"
    )
    removal_reason = models.CharField(max_length=200, blank=True)

    class Meta:
        abstract = True


class CommunityPost(RemovableContent):
    community = models.ForeignKey(Community, on_delete=models.CASCADE, related_name="posts")
    author = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="community_posts")
    body = models.TextField(max_length=4000)
    link_url = models.URLField(max_length=500, blank=True)
    is_pinned = models.BooleanField(default=False)
    comment_count = models.PositiveIntegerField(default=0)
    edited_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        indexes = [models.Index(fields=["community", "-created_at"])]


class CommunityComment(RemovableContent):
    post = models.ForeignKey(CommunityPost, on_delete=models.CASCADE, related_name="comments")
    author = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="community_comments")
    body = models.TextField(max_length=1000)

    class Meta:
        indexes = [models.Index(fields=["post", "created_at"])]


class ModLogEntry(TimeStampedModel):
    """Who did what in a community's moderation. Visible to its moderators."""

    class Action(models.TextChoices):
        APPROVE_MEMBER = "approve_member", "Approved a join request"
        DECLINE_MEMBER = "decline_member", "Declined a join request"
        REMOVE_MEMBER = "remove_member", "Removed a member"
        BAN_MEMBER = "ban_member", "Banned a member"
        UNBAN_MEMBER = "unban_member", "Lifted a ban"
        CHANGE_ROLE = "change_role", "Changed a role"
        TRANSFER_OWNERSHIP = "transfer_ownership", "Transferred ownership"
        REMOVE_POST = "remove_post", "Removed a post"
        RESTORE_POST = "restore_post", "Restored a post"
        PIN_POST = "pin_post", "Pinned a post"
        UNPIN_POST = "unpin_post", "Unpinned a post"
        REMOVE_COMMENT = "remove_comment", "Removed a comment"
        UPDATE_SETTINGS = "update_settings", "Updated community settings"

    community = models.ForeignKey(Community, on_delete=models.CASCADE, related_name="mod_log")
    actor = models.ForeignKey(settings.AUTH_USER_MODEL, null=True, on_delete=models.SET_NULL, related_name="+")
    action = models.CharField(max_length=20, choices=Action.choices)
    target_user = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.SET_NULL, related_name="+"
    )
    target_id = models.UUIDField(null=True, blank=True)  # post or comment
    reason = models.CharField(max_length=200, blank=True)
    details = models.JSONField(default=dict, blank=True)  # e.g. {"from": "member", "to": "moderator"}

    class Meta:
        indexes = [models.Index(fields=["community", "-created_at"])]
