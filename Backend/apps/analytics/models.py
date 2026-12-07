from django.db import models


class DailyMetric(models.Model):
    """
    One anonymous daily total (ADR-047), such as "posts created on 2026-12-06" or "active users on
    Android". There is no user column and no per-person event table: only the totals are stored.
    Dates are UTC days. An empty `dimension` is the overall total; otherwise it's a breakdown
    (platform, post kind, provider...).
    """

    date = models.DateField()
    metric = models.CharField(max_length=50)
    dimension = models.CharField(max_length=40, blank=True, default="")
    value = models.BigIntegerField(default=0)
    updated_at = models.DateTimeField(auto_now=True)

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["date", "metric", "dimension"], name="unique_daily_metric"),
        ]
        indexes = [models.Index(fields=["metric", "date"])]
        ordering = ("-date", "metric", "dimension")

    def __str__(self):
        label = f"{self.metric}[{self.dimension}]" if self.dimension else self.metric
        return f"{self.date} {label}: {self.value}"
