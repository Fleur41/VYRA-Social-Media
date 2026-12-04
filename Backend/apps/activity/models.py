from django.conf import settings
from django.db import models


class DailyUsage(models.Model):
    """
    Time spent in the app per day, reported by the app itself (it measures foreground time
    on the device). Only the total per day is kept, for USAGE_RETENTION_DAYS.
    """

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="daily_usage")
    date = models.DateField()
    seconds = models.PositiveIntegerField(default=0)
    updated_at = models.DateTimeField(auto_now=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["user", "date"], name="unique_daily_usage")]
        ordering = ("-date",)

    def __str__(self):
        return f"{self.user_id} {self.date}: {self.seconds}s"
