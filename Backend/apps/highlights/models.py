from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


class Highlight(TimeStampedModel):
    """
    A named set of the owner's stories kept on their profile after the 24 hours. A story in
    any highlight isn't purged at expiry (apps/stories/tasks.py); removing it from its last
    highlight lets the purge take it, unless the owner keeps a story archive.
    """

    owner = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="highlights")
    title = models.CharField(max_length=30)
    cover = models.ForeignKey("stories.Story", null=True, blank=True, on_delete=models.SET_NULL, related_name="+")
    position = models.PositiveIntegerField(default=0)

    class Meta:
        ordering = ("position", "created_at")
        indexes = [models.Index(fields=["owner", "position"])]


class HighlightItem(models.Model):
    highlight = models.ForeignKey(Highlight, on_delete=models.CASCADE, related_name="items")
    story = models.ForeignKey("stories.Story", on_delete=models.CASCADE, related_name="highlight_items")
    position = models.PositiveIntegerField(default=0)
    added_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ("position", "added_at")
        constraints = [models.UniqueConstraint(fields=["highlight", "story"], name="unique_highlight_story")]

    def __str__(self):
        return f"{self.story_id} in {self.highlight_id}"
