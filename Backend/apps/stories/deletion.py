from django.db.models import Count, OuterRef, Subquery, Value
from django.db.models.functions import Coalesce
from django.dispatch import receiver

from apps.accounts.signals import account_deleting

from .models import Story, StoryView


@receiver(account_deleting)
def collect(sender, user, **kwargs):
    viewed = set(StoryView.objects.filter(viewer=user).values_list("story_id", flat=True))

    def recount():
        views = StoryView.objects.filter(story=OuterRef("pk")).order_by().values("story").annotate(n=Count("pk"))
        Story.objects.filter(pk__in=viewed).update(view_count=Coalesce(Subquery(views.values("n")[:1]), Value(0)))

    return recount
