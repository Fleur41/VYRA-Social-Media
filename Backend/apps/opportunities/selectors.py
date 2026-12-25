from django.db.models import Exists, OuterRef, Q
from django.db.models.functions import Coalesce
from django.utils import timezone
from rest_framework.exceptions import NotFound

from apps.communities.models import Community, Membership
from apps.social_graph.selectors import blocked_user_ids
from common.tags import filter_by_tag

from .models import Opportunity, OpportunityResponse, SavedOpportunity

PUBLIC_STATUSES = (Opportunity.Status.OPEN, Opportunity.Status.CLOSED)


def visible_opportunities(viewer):
    """
    Open and closed listings anyone may see, plus the viewer's own listings in any
    state. Listings in a private community are for its members; blocked or
    deactivated organizers are hidden.
    """
    member_of = Membership.objects.filter(user=viewer, status=Membership.Status.ACTIVE).values("community_id")
    community_ok = (
        Q(community__isnull=True)
        | Q(community__visibility=Community.Visibility.PUBLIC, community__is_suspended=False)
        | Q(community_id__in=member_of, community__is_suspended=False)
    )
    return (
        Opportunity.objects.filter(organizer__is_active=True)
        .filter((Q(status__in=PUBLIC_STATUSES) & community_ok) | Q(organizer=viewer))
        .exclude(organizer_id__in=blocked_user_ids(viewer))
        .select_related("organizer", "community")
        .annotate(
            viewer_saved=Exists(SavedOpportunity.objects.filter(opportunity=OuterRef("pk"), user=viewer)),
            viewer_remind=Exists(SavedOpportunity.objects.filter(opportunity=OuterRef("pk"), user=viewer, remind=True)),
            viewer_responded=Exists(
                OpportunityResponse.objects.filter(
                    opportunity=OuterRef("pk"), user=viewer, status=OpportunityResponse.Status.SENT
                )
            ),
        )
    )


def get_opportunity(viewer, opportunity_id):
    opp = visible_opportunities(viewer).filter(pk=opportunity_id).first()
    if opp is None:
        raise NotFound("Opportunity not found.")
    return opp


def filter_listings(qs, params):
    """Search filters for the discovery list (see docs/API.md)."""
    status = params.get("status", "open")
    if status in PUBLIC_STATUSES:
        qs = qs.filter(status=status)
    if q := params.get("q", "").strip():
        qs = qs.filter(Q(title__icontains=q) | Q(description__icontains=q))
    if kind := params.get("kind"):
        qs = qs.filter(kind=kind)
    if location_type := params.get("location_type"):
        qs = qs.filter(location_type=location_type)
    if topic := params.get("topic", "").strip():
        qs = filter_by_tag(qs, "topics", topic)
    if community := params.get("community"):
        qs = qs.filter(community__slug=community.lower())
    if params.get("is_paid") in ("true", "false"):
        qs = qs.filter(is_paid=params["is_paid"] == "true")
    if starts_after := params.get("starts_after"):
        qs = qs.filter(starts_at__gte=starts_after)
    if starts_before := params.get("starts_before"):
        qs = qs.filter(starts_at__lte=starts_before)
    if params.get("include_past") not in ("1", "true"):
        # Hide listings that have finished; undated listings stay until closed.
        last_date = Coalesce("ends_at", "starts_at", "apply_by")
        qs = qs.annotate(_last_date=last_date).filter(Q(_last_date__isnull=True) | Q(_last_date__gte=timezone.now()))
    return qs
