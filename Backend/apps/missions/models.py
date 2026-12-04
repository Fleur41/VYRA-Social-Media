from django.conf import settings
from django.core.validators import MaxValueValidator
from django.db import models

from common.models import TimeStampedModel


class MissionTemplate(TimeStampedModel):
    class Category(models.TextChoices):
        CREATE = "create", "Create"
        LEARN = "learn", "Learn"
        LANGUAGE = "language", "Language"
        COMMUNITY = "community", "Community"
        CAREER = "career", "Career"

    slug = models.SlugField(max_length=60, unique=True)
    title = models.CharField(max_length=100)
    summary = models.CharField(max_length=200)
    goal = models.TextField(max_length=1000)
    category = models.CharField(max_length=20, choices=Category.choices)
    duration_days = models.PositiveSmallIntegerField(default=7)
    # Matched against the user's selected interests for suggestions (only with consent).
    interest_tags = models.JSONField(default=list, blank=True)
    reward_badge = models.CharField(max_length=60, blank=True)
    reward_points = models.PositiveIntegerField(default=0)
    is_active = models.BooleanField(default=True)
    position = models.PositiveSmallIntegerField(default=0)

    class Meta:
        ordering = ("position", "title")

    def __str__(self):
        return self.title


class MissionStep(models.Model):
    class Kind(models.TextChoices):
        MANUAL = "manual", "Mark as done yourself"
        CREATE_POST = "create_post", "Publish a post"
        CREATE_REEL = "create_reel", "Publish a reel"
        CREATE_STORY = "create_story", "Share a story"
        FOLLOW_ACCOUNTS = "follow_accounts", "Follow accounts"
        START_CONVERSATION = "start_conversation", "Message someone"

    template = models.ForeignKey(MissionTemplate, on_delete=models.CASCADE, related_name="steps")
    position = models.PositiveSmallIntegerField()
    title = models.CharField(max_length=120)
    description = models.TextField(max_length=1000, blank=True)
    kind = models.CharField(max_length=20, choices=Kind.choices, default=Kind.MANUAL)
    target_count = models.PositiveSmallIntegerField(default=1)
    resources = models.JSONField(default=list, blank=True)  # [{"title": ..., "url": ...}]

    class Meta:
        ordering = ("position",)
        constraints = [models.UniqueConstraint(fields=["template", "position"], name="unique_step_position")]

    def __str__(self):
        return f"{self.template.slug} #{self.position}"


class MissionEnrollment(TimeStampedModel):
    class Status(models.TextChoices):
        ACTIVE = "active", "Active"
        PAUSED = "paused", "Paused"
        COMPLETED = "completed", "Completed"
        CANCELLED = "cancelled", "Cancelled"

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="mission_enrollments")
    template = models.ForeignKey(MissionTemplate, on_delete=models.PROTECT, related_name="enrollments")
    status = models.CharField(max_length=10, choices=Status.choices, default=Status.ACTIVE, db_index=True)
    due_at = models.DateTimeField()
    completed_at = models.DateTimeField(null=True, blank=True)
    reminders_enabled = models.BooleanField(default=False)  # opt-in
    reminder_hour_utc = models.PositiveSmallIntegerField(default=18, validators=[MaxValueValidator(23)])
    last_reminded_on = models.DateField(null=True, blank=True)

    class Meta:
        constraints = [
            models.UniqueConstraint(
                fields=["user", "template"],
                condition=models.Q(status__in=["active", "paused"]),
                name="one_open_enrollment_per_mission",
            )
        ]


class StepProgress(models.Model):
    enrollment = models.ForeignKey(MissionEnrollment, on_delete=models.CASCADE, related_name="progress")
    step = models.ForeignKey(MissionStep, on_delete=models.CASCADE, related_name="+")
    count = models.PositiveSmallIntegerField(default=0)
    completed_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["enrollment", "step"], name="unique_step_progress")]

    def __str__(self):
        return f"{self.enrollment_id}/{self.step_id}: {self.count}"


class PointsEntry(models.Model):
    """
    Points earned. A mission pays its reward_points once per person, ever: leaving and
    rejoining a mission can't earn them twice. Points have no cash value and can't be spent yet.
    """

    class Reason(models.TextChoices):
        MISSION_COMPLETED = "mission_completed", "Mission completed"

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="points_entries")
    reason = models.CharField(max_length=20, choices=Reason.choices, default=Reason.MISSION_COMPLETED)
    template = models.ForeignKey(MissionTemplate, on_delete=models.PROTECT, related_name="+")
    enrollment = models.ForeignKey(
        MissionEnrollment, null=True, blank=True, on_delete=models.SET_NULL, related_name="+"
    )
    points = models.PositiveIntegerField()
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ("-created_at",)
        constraints = [models.UniqueConstraint(fields=["user", "template"], name="points_once_per_mission")]

    def __str__(self):
        return f"{self.user_id} +{self.points}"
