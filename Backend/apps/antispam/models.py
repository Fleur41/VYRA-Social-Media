from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


class BlockedTerm(TimeStampedModel):
    """
    A phrase staff block everywhere people write (known scam domains, spam phrases). Matched
    case-insensitively on word boundaries. Managed in the admin; keep the list short and specific,
    because a blocked term stops the write outright.
    """

    term = models.CharField(max_length=100, unique=True)
    note = models.CharField(max_length=200, blank=True, help_text="Why it's blocked (staff only)")
    is_active = models.BooleanField(default=True)

    def save(self, *args, **kwargs):
        self.term = self.term.strip().lower()
        super().save(*args, **kwargs)

    def __str__(self):
        return self.term


class SpamSignal(models.Model):
    """
    One write stopped by a spam check, for staff to spot abuse. Holds the rule and where, never
    the text. Deleted after ANTISPAM_SIGNAL_RETENTION_DAYS.
    """

    class Rule(models.TextChoices):
        REPEATED = "repeated", "Same text again and again"
        TOO_MANY_LINKS = "too_many_links", "Too many links"
        NEW_ACCOUNT_LINKS = "new_account_links", "Links from a brand-new account"
        TOO_MANY_MENTIONS = "too_many_mentions", "Too many mentions"
        BLOCKED_TERM = "blocked_term", "Blocked term"

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="spam_signals")
    surface = models.CharField(max_length=20)  # comment, message, post, community_post, ...
    rule = models.CharField(max_length=20, choices=Rule.choices)
    created_at = models.DateTimeField(auto_now_add=True, db_index=True)

    class Meta:
        ordering = ("-created_at",)
        indexes = [models.Index(fields=["user", "-created_at"])]

    def __str__(self):
        return f"{self.rule} on {self.surface}"
