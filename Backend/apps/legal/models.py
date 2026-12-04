from django.conf import settings
from django.db import models
from django.utils import timezone

from common.models import TimeStampedModel


class LegalDocument(TimeStampedModel):
    """
    One published version of the Terms, Privacy Policy or Community Guidelines. The text
    lives at `url` (the website); staff publish a new version here when it changes. The
    current version of each kind is the latest whose published_at has passed.
    """

    class Kind(models.TextChoices):
        TERMS = "terms", "Terms of Service"
        PRIVACY = "privacy", "Privacy Policy"
        COMMUNITY_GUIDELINES = "community_guidelines", "Community Guidelines"

    kind = models.CharField(max_length=24, choices=Kind.choices)
    version = models.CharField(max_length=20, help_text='e.g. "2026-12-01"')
    title = models.CharField(max_length=120)
    url = models.URLField()
    summary_of_changes = models.TextField(blank=True, help_text="Shown when people are asked to accept again")
    requires_acceptance = models.BooleanField(
        default=True, help_text="Off for informational updates people don't need to accept"
    )
    published_at = models.DateTimeField(default=timezone.now)

    class Meta:
        ordering = ("kind", "-published_at")
        constraints = [models.UniqueConstraint(fields=["kind", "version"], name="unique_legal_version")]

    def __str__(self):
        return f"{self.get_kind_display()} {self.version}"


class Acceptance(models.Model):
    """Proof that a person accepted a document version: kept for as long as the account exists."""

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="legal_acceptances")
    document = models.ForeignKey(LegalDocument, on_delete=models.PROTECT, related_name="acceptances")
    accepted_at = models.DateTimeField(auto_now_add=True)
    ip_address = models.GenericIPAddressField(null=True, blank=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["user", "document"], name="unique_acceptance")]

    def __str__(self):
        return f"{self.user_id} accepted {self.document_id}"
