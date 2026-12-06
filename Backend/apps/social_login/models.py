from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


class SocialIdentity(TimeStampedModel):
    """
    A Google or Apple account linked to a VYRA user. The VYRA user (Django JWT) stays the only
    source of truth (ADR-043): the provider only proves who is signing in, then VYRA issues its
    own tokens. `subject` is the provider's stable account id (`sub`), never the email.
    """

    class Provider(models.TextChoices):
        GOOGLE = "google", "Google"
        APPLE = "apple", "Apple"

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="social_identities")
    provider = models.CharField(max_length=10, choices=Provider.choices)
    subject = models.CharField(max_length=255)
    email = models.EmailField(blank=True)  # as the provider reported it when linked; shown only to the owner
    last_used_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["provider", "subject"], name="unique_social_subject"),
            models.UniqueConstraint(fields=["user", "provider"], name="one_social_identity_per_provider"),
        ]
