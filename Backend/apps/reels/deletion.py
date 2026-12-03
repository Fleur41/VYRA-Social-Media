from django.db.models import Count, OuterRef, Subquery, Value
from django.db.models.functions import Coalesce
from django.dispatch import receiver

from apps.accounts.signals import account_deleting

from .models import Audio, ReelAudio


@receiver(account_deleting)
def collect(sender, user, **kwargs):
    """Sounds by other creators that the user's reels used."""
    used = set(ReelAudio.objects.filter(reel__author=user).values_list("audio_id", flat=True))

    def recount():
        links = ReelAudio.objects.filter(audio=OuterRef("pk")).order_by().values("audio").annotate(n=Count("pk"))
        Audio.objects.filter(pk__in=used).update(use_count=Coalesce(Subquery(links.values("n")[:1]), Value(0)))

    return recount
