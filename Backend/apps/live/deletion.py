from django.db.models import Count, OuterRef, Subquery, Value
from django.db.models.functions import Coalesce
from django.dispatch import receiver

from apps.accounts.signals import account_deleting

from .models import LiveSession, LiveViewer


@receiver(account_deleting)
def collect(sender, user, **kwargs):
    watching = set(
        LiveViewer.objects.filter(user=user, left_at__isnull=True, session__status=LiveSession.Status.LIVE).values_list(
            "session_id", flat=True
        )
    )

    def recount():
        now_watching = LiveViewer.objects.filter(session=OuterRef("pk"), left_at__isnull=True, is_removed=False)
        now_watching = now_watching.order_by().values("session").annotate(n=Count("pk")).values("n")[:1]
        LiveSession.objects.filter(pk__in=watching).update(viewer_count=Coalesce(Subquery(now_watching), Value(0)))

    return recount
