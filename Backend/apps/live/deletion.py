from django.db import transaction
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

    hosting = list(
        LiveSession.objects.filter(host=user, status=LiveSession.Status.LIVE).values_list("room_name", flat=True)
    )

    def cleanup():
        from .services import _provider_call

        for room in hosting:  # the session rows are gone, so nothing else would close the stream
            transaction.on_commit(lambda room=room: _provider_call("end_room", room))
        now_watching = LiveViewer.objects.filter(session=OuterRef("pk"), left_at__isnull=True, is_removed=False)
        now_watching = now_watching.order_by().values("session").annotate(n=Count("pk")).values("n")[:1]
        LiveSession.objects.filter(pk__in=watching).update(viewer_count=Coalesce(Subquery(now_watching), Value(0)))

    return cleanup
