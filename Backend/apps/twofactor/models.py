from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


class TwoFactorDevice(TimeStampedModel):
    """
    An authenticator app linked to an account. Unconfirmed until the first correct code, and
    only confirmed devices are asked for at sign-in. The secret is encrypted (crypto.py).
    """

    user = models.OneToOneField(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="two_factor")
    secret_encrypted = models.TextField()
    confirmed_at = models.DateTimeField(null=True, blank=True)
    # The last time step accepted; codes from it or earlier are refused (no replay).
    last_used_step = models.BigIntegerField(default=0)

    def __str__(self):
        return f"2FA for {self.user_id} ({'on' if self.confirmed_at else 'setting up'})"


class RecoveryCode(TimeStampedModel):
    """Single-use backup codes for a lost phone. Only a keyed hash is stored."""

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="recovery_codes")
    code_hash = models.CharField(max_length=64, db_index=True)
    used_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        indexes = [models.Index(fields=["user", "used_at"])]
