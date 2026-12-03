from django.db.models import Count, OuterRef, Subquery, Value
from django.db.models.functions import Coalesce
from django.dispatch import receiver

from apps.accounts.signals import account_deleting

from .models import Opportunity, OpportunityResponse, SavedOpportunity


def _count(qs):
    return Coalesce(
        Subquery(
            qs.filter(opportunity=OuterRef("pk"))
            .order_by()
            .values("opportunity")
            .annotate(n=Count("pk"))
            .values("n")[:1]
        ),
        Value(0),
    )


@receiver(account_deleting)
def collect(sender, user, **kwargs):
    touched = set(SavedOpportunity.objects.filter(user=user).values_list("opportunity_id", flat=True))
    touched |= set(OpportunityResponse.objects.filter(user=user).values_list("opportunity_id", flat=True))

    def recount():
        Opportunity.objects.filter(pk__in=touched).update(
            save_count=_count(SavedOpportunity.objects.all()),
            response_count=_count(OpportunityResponse.objects.filter(status=OpportunityResponse.Status.SENT)),
        )

    return recount
