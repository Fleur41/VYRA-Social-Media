"""
"Download your data": a ZIP of everything VYRA holds about an account, built in
the worker, stored privately and served through short-lived signed links.
Archives are deleted DATA_EXPORT_TTL_DAYS after they're ready. See ADR-025.
"""

import uuid

from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


def export_upload_to(instance, filename):
    return f"exports/{instance.user_id}/{uuid.uuid4().hex}.zip"


class DataExport(TimeStampedModel):
    class Status(models.TextChoices):
        PENDING = "pending", "Queued"
        RUNNING = "running", "Preparing"
        READY = "ready", "Ready to download"
        FAILED = "failed", "Failed"
        EXPIRED = "expired", "Expired"

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="data_exports")
    status = models.CharField(max_length=10, choices=Status.choices, default=Status.PENDING, db_index=True)
    file = models.FileField(upload_to=export_upload_to, blank=True)
    size_bytes = models.PositiveBigIntegerField(default=0)
    error = models.CharField(max_length=200, blank=True)
    completed_at = models.DateTimeField(null=True, blank=True)
    expires_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        indexes = [models.Index(fields=["user", "-created_at"])]
