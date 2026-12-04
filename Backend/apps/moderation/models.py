"""
Platform moderation: user reports (and automatic flags) go into a staff queue.
Moderators dismiss them or act (remove content, warn, suspend, end a live);
every action is recorded, shown to the affected person and can be appealed
once. See docs/ARCHITECTURE.md (ADR-024).
"""

from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


class Report(TimeStampedModel):
    """A report about content or an account. Reviewed by staff."""

    class Reason(models.TextChoices):
        SPAM = "spam", "Spam"
        HARASSMENT = "harassment", "Harassment or bullying"
        HATE = "hate", "Hate speech"
        VIOLENCE = "violence", "Violence or dangerous content"
        NUDITY = "nudity", "Nudity or sexual content"
        SCAM = "scam", "Scam or fraud"
        IMPERSONATION = "impersonation", "Impersonation"
        INTELLECTUAL_PROPERTY = "ip", "Intellectual property"
        SELF_HARM = "self_harm", "Self-harm"
        HARMFUL_AI = "harmful_ai", "Harmful or wrong AI reply"
        OTHER = "other", "Other"

    class Status(models.TextChoices):
        OPEN = "open", "Open"
        REVIEWING = "reviewing", "Under review"
        ACTIONED = "actioned", "Action taken"
        DISMISSED = "dismissed", "Dismissed"

    class TargetType(models.TextChoices):
        POST = "post", "Post"
        COMMENT = "comment", "Comment"
        USER = "user", "Account"
        COMMUNITY = "community", "Community"
        COMMUNITY_POST = "community_post", "Community post"
        COMMUNITY_COMMENT = "community_comment", "Community comment"
        LIVE = "live", "Live"
        LIVE_COMMENT = "live_comment", "Live chat message"
        OPPORTUNITY = "opportunity", "Opportunity"
        AURI_MESSAGE = "auri_message", "AURI reply"
        MESSAGE = "message", "Direct message"
        STORY = "story", "Story"

    reporter = models.ForeignKey(
        settings.AUTH_USER_MODEL, on_delete=models.SET_NULL, null=True, related_name="reports_made"
    )
    is_automatic = models.BooleanField(default=False)  # filed by a VYRA check, not a person
    target_type = models.CharField(max_length=20, choices=TargetType.choices, default="", db_index=True)
    target_id = models.UUIDField(null=True, blank=True)  # the reported object's id, kept after it's deleted
    post = models.ForeignKey("posts.Post", null=True, blank=True, on_delete=models.SET_NULL, related_name="reports")
    comment = models.ForeignKey(
        "interactions.Comment", null=True, blank=True, on_delete=models.SET_NULL, related_name="reports"
    )
    reported_user = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.SET_NULL, related_name="reports_received"
    )
    community = models.ForeignKey(
        "communities.Community", null=True, blank=True, on_delete=models.SET_NULL, related_name="reports"
    )
    community_post = models.ForeignKey(
        "communities.CommunityPost", null=True, blank=True, on_delete=models.SET_NULL, related_name="reports"
    )
    community_comment = models.ForeignKey(
        "communities.CommunityComment", null=True, blank=True, on_delete=models.SET_NULL, related_name="reports"
    )
    live_session = models.ForeignKey(
        "live.LiveSession", null=True, blank=True, on_delete=models.SET_NULL, related_name="reports"
    )
    live_comment = models.ForeignKey(
        "live.LiveComment", null=True, blank=True, on_delete=models.SET_NULL, related_name="reports"
    )
    opportunity = models.ForeignKey(
        "opportunities.Opportunity", null=True, blank=True, on_delete=models.SET_NULL, related_name="reports"
    )
    auri_message = models.ForeignKey(
        "auri.AuriMessage", null=True, blank=True, on_delete=models.SET_NULL, related_name="reports"
    )
    message = models.ForeignKey(
        "messaging.Message", null=True, blank=True, on_delete=models.SET_NULL, related_name="reports"
    )
    story = models.ForeignKey("stories.Story", null=True, blank=True, on_delete=models.SET_NULL, related_name="reports")
    reason = models.CharField(max_length=20, choices=Reason.choices)
    details = models.TextField(max_length=1000, blank=True)
    # The reported text as it was when reported, so evidence survives edits and deletion.
    # Cleared MODERATION_SNAPSHOT_RETENTION_DAYS after the report is resolved.
    content_snapshot = models.TextField(blank=True)
    status = models.CharField(max_length=20, choices=Status.choices, default=Status.OPEN)
    assigned_to = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.SET_NULL, related_name="+"
    )
    resolved_at = models.DateTimeField(null=True, blank=True)
    resolved_by = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.SET_NULL, related_name="+"
    )

    class Meta:
        indexes = [
            models.Index(fields=["status", "-created_at"]),
            models.Index(fields=["target_type", "target_id", "status"]),
        ]
        permissions = [("review_report", "Can review reports and take moderation actions")]


class ModerationAction(TimeStampedModel):
    """An enforcement decision. The affected person sees it (minus internal notes) and can appeal it once."""

    class Kind(models.TextChoices):
        REMOVE_CONTENT = "remove_content", "Content removed"
        WARN = "warn", "Warning"
        SUSPEND = "suspend", "Account suspended"
        END_LIVE = "end_live", "Live ended"

    kind = models.CharField(max_length=20, choices=Kind.choices)
    report = models.ForeignKey(Report, null=True, blank=True, on_delete=models.SET_NULL, related_name="actions")
    moderator = models.ForeignKey(settings.AUTH_USER_MODEL, null=True, on_delete=models.SET_NULL, related_name="+")
    target_user = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, on_delete=models.SET_NULL, related_name="moderation_actions"
    )
    target_type = models.CharField(max_length=20, choices=Report.TargetType.choices, blank=True)
    target_id = models.UUIDField(null=True, blank=True)
    reason = models.CharField(max_length=20, choices=Report.Reason.choices)
    note = models.CharField(max_length=500, blank=True)  # shown to the affected person
    internal_note = models.CharField(max_length=1000, blank=True)  # staff only
    expires_at = models.DateTimeField(null=True, blank=True)  # suspensions; null = until lifted
    reversed_at = models.DateTimeField(null=True, blank=True)
    reversed_by = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.SET_NULL, related_name="+"
    )

    class Meta:
        indexes = [models.Index(fields=["target_user", "-created_at"]), models.Index(fields=["kind", "expires_at"])]

    @property
    def is_active(self):
        return self.reversed_at is None


class Appeal(TimeStampedModel):
    class Status(models.TextChoices):
        OPEN = "open", "Waiting for review"
        UPHELD = "upheld", "Decision upheld"
        OVERTURNED = "overturned", "Decision overturned"

    action = models.OneToOneField(ModerationAction, on_delete=models.CASCADE, related_name="appeal")
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="appeals")
    message = models.TextField(max_length=1000)
    status = models.CharField(max_length=12, choices=Status.choices, default=Status.OPEN, db_index=True)
    decided_by = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.SET_NULL, related_name="+"
    )
    decided_at = models.DateTimeField(null=True, blank=True)
    decision_note = models.CharField(max_length=500, blank=True)  # shown to the person
