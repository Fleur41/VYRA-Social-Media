from django.db import models

from common.models import TimeStampedModel


class Topic(TimeStampedModel):
    """
    An Explore tab (Music, Gaming, ...), curated by staff as a set of hashtags.
    "For You" and "Trending" aren't topics: they're computed for each person.
    """

    slug = models.SlugField(max_length=40, unique=True)
    name = models.CharField(max_length=40)
    hashtags = models.JSONField(default=list, help_text="Lowercase hashtag names without '#'.")
    position = models.PositiveSmallIntegerField(default=100)
    is_active = models.BooleanField(default=True)

    class Meta:
        ordering = ("position", "name")

    def __str__(self):
        return self.name

    def save(self, *args, **kwargs):
        self.hashtags = sorted({str(t).strip().lstrip("#").lower() for t in self.hashtags if str(t).strip()})
        super().save(*args, **kwargs)
