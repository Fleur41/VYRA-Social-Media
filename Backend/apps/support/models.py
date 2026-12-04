import uuid

from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


def screenshot_upload_to(instance, filename):
    ext = filename.rsplit(".", 1)[-1].lower() if "." in filename else "jpg"
    return f"support/{instance.user_id}/{uuid.uuid4().hex}.{ext}"


class ProblemReport(TimeStampedModel):
    """
    'Report a problem' from Settings: a bug or account issue for the VYRA team (abuse goes
    through moderation reports instead). Closed reports are deleted after SUPPORT_RETENTION_DAYS.
    """

    class Category(models.TextChoices):
        BUG = "bug", "Something isn't working"
        ACCOUNT = "account", "Account or sign-in"
        PRIVACY = "privacy", "Privacy or data"
        FEEDBACK = "feedback", "Idea or feedback"
        OTHER = "other", "Something else"

    class Status(models.TextChoices):
        OPEN = "open", "Open"
        IN_PROGRESS = "in_progress", "In progress"
        CLOSED = "closed", "Closed"

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="problem_reports")
    category = models.CharField(max_length=10, choices=Category.choices)
    description = models.TextField(max_length=2000)
    screenshot = models.ImageField(upload_to=screenshot_upload_to, blank=True)
    app_version = models.CharField(max_length=40, blank=True)
    device_model = models.CharField(max_length=80, blank=True)
    os_version = models.CharField(max_length=40, blank=True)
    status = models.CharField(max_length=12, choices=Status.choices, default=Status.OPEN, db_index=True)
    reply = models.TextField(blank=True, help_text="Shown to the person in the app")
    closed_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        ordering = ("-created_at",)
