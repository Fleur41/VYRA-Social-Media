from django.db.models import Count, OuterRef, Subquery, Value
from django.db.models.functions import Coalesce
from django.dispatch import receiver

from apps.accounts.signals import account_deleting

from .models import Post


@receiver(account_deleting)
def collect(sender, user, **kwargs):
    """Originals the user reposted lose a repost."""
    originals = set(Post.objects.filter(author=user, repost_of__isnull=False).values_list("repost_of_id", flat=True))

    def recount():
        reposts = Post.objects.filter(repost_of=OuterRef("pk")).order_by().values("repost_of").annotate(n=Count("pk"))
        Post.objects.filter(pk__in=originals).update(repost_count=Coalesce(Subquery(reposts.values("n")[:1]), Value(0)))

    return recount
