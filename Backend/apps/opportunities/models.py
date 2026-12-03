"""
Opportunities: collaborations, projects, learning events, creator partnerships
and volunteering. There is deliberately no "job" kind: VYRA shows who posted a
listing and never promises employment. Listings whose text looks like a known
scam pattern wait for staff review before anyone else can see them.
See docs/ARCHITECTURE.md (ADR-022).
"""

from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


class Opportunity(TimeStampedModel):
    class Kind(models.TextChoices):
        COLLABORATION = "collaboration", "Collaboration"
        PROJECT = "project", "Project"
        LEARNING = "learning", "Learning event"
        EVENT = "event", "Event or meetup"
        CREATOR_PARTNERSHIP = "creator_partnership", "Creator partnership"
        VOLUNTEER = "volunteer", "Volunteering"

    class LocationType(models.TextChoices):
        REMOTE = "remote", "Remote"
        IN_PERSON = "in_person", "In person"
        HYBRID = "hybrid", "Hybrid"

    class Status(models.TextChoices):
        OPEN = "open", "Open"
        CLOSED = "closed", "Closed"
        UNDER_REVIEW = "under_review", "Waiting for review"  # visible only to the organizer
        REMOVED = "removed", "Removed by moderators"  # visible only to the organizer

    organizer = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="opportunities")
    community = models.ForeignKey(
        "communities.Community", null=True, blank=True, on_delete=models.CASCADE, related_name="opportunities"
    )
    kind = models.CharField(max_length=20, choices=Kind.choices)
    title = models.CharField(max_length=120)
    description = models.TextField(max_length=4000)
    topics = models.JSONField(default=list, blank=True)
    location_type = models.CharField(max_length=10, choices=LocationType.choices, default=LocationType.REMOTE)
    location_text = models.CharField(max_length=120, blank=True)  # coarse, e.g. "Nairobi"; never coordinates
    timezone = models.CharField(max_length=64, default="UTC")  # IANA name the organizer works in
    starts_at = models.DateTimeField(null=True, blank=True)
    ends_at = models.DateTimeField(null=True, blank=True)
    apply_by = models.DateTimeField(null=True, blank=True)
    is_paid = models.BooleanField(default=False)
    compensation = models.CharField(max_length=120, blank=True)
    external_url = models.URLField(max_length=500, blank=True)
    accessibility_notes = models.CharField(max_length=500, blank=True)
    status = models.CharField(max_length=15, choices=Status.choices, default=Status.OPEN, db_index=True)
    review_flags = models.JSONField(default=list, blank=True)  # which automatic checks matched
    removal_reason = models.CharField(max_length=200, blank=True)
    response_count = models.PositiveIntegerField(default=0)
    save_count = models.PositiveIntegerField(default=0)

    class Meta:
        verbose_name_plural = "opportunities"
        indexes = [
            models.Index(fields=["status", "-created_at"]),
            models.Index(fields=["status", "starts_at"]),
        ]

    def __str__(self):
        return self.title


class SavedOpportunity(TimeStampedModel):
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="saved_opportunities")
    opportunity = models.ForeignKey(Opportunity, on_delete=models.CASCADE, related_name="saves")
    remind = models.BooleanField(default=False)  # opt-in reminder before the deadline or start
    reminded_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["user", "opportunity"], name="unique_saved_opportunity")]


class OpportunityResponse(TimeStampedModel):
    """'I'm interested': a short note shared only with the organizer."""

    class Status(models.TextChoices):
        SENT = "sent", "Sent"
        WITHDRAWN = "withdrawn", "Withdrawn"

    opportunity = models.ForeignKey(Opportunity, on_delete=models.CASCADE, related_name="responses")
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="opportunity_responses")
    message = models.TextField(max_length=1000, blank=True)
    status = models.CharField(max_length=10, choices=Status.choices, default=Status.SENT)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["opportunity", "user"], name="unique_opportunity_response")]
        indexes = [models.Index(fields=["opportunity", "status", "-created_at"])]
