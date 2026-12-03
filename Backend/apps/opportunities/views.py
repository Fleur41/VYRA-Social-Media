from drf_spectacular.utils import OpenApiParameter, extend_schema
from rest_framework import generics, status
from rest_framework.exceptions import NotFound
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.communities.models import Community

from . import selectors, services
from .models import Opportunity, OpportunityResponse, SavedOpportunity
from .serializers import (
    MyResponseSerializer,
    OpportunityResponseSerializer,
    OpportunitySerializer,
    OpportunityWriteSerializer,
    RespondSerializer,
    SavedOpportunitySerializer,
    SaveSerializer,
)

TAGS = ["opportunities"]


def _community(slug):
    if not slug:
        return None
    community = Community.objects.filter(slug=slug.lower(), is_suspended=False).first()
    if community is None:
        raise NotFound("Community not found.")
    return community


def _out(request, opp):
    fresh = selectors.get_opportunity(request.user, opp.pk)
    return OpportunitySerializer(fresh, context={"request": request}).data


@extend_schema(
    tags=TAGS,
    parameters=[
        OpenApiParameter("q", str),
        OpenApiParameter("kind", str, enum=[c[0] for c in Opportunity.Kind.choices]),
        OpenApiParameter("location_type", str, enum=[c[0] for c in Opportunity.LocationType.choices]),
        OpenApiParameter("topic", str),
        OpenApiParameter("community", str, description="Community slug"),
        OpenApiParameter("is_paid", bool),
        OpenApiParameter("starts_after", str, description="ISO 8601 date-time"),
        OpenApiParameter("starts_before", str, description="ISO 8601 date-time"),
        OpenApiParameter("include_past", bool),
        OpenApiParameter("status", str, enum=["open", "closed"], description="Default: open"),
    ],
)
class OpportunityListCreateView(generics.ListAPIView):
    """Find opportunities and events, or post one."""

    queryset = Opportunity.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = OpportunitySerializer

    def get_throttles(self):
        self.throttle_scope = "opportunities" if self.request.method == "POST" else None
        return super().get_throttles()

    def get_queryset(self):
        qs = selectors.visible_opportunities(self.request.user)
        return selectors.filter_listings(qs, self.request.query_params)

    @extend_schema(request=OpportunityWriteSerializer, responses={201: OpportunitySerializer})
    def post(self, request):
        ser = OpportunityWriteSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        data = dict(ser.validated_data)
        opp = services.create_opportunity(request.user, community=_community(data.pop("community", None)), **data)
        return Response(_out(request, opp), status=status.HTTP_201_CREATED)


@extend_schema(tags=TAGS)
class OpportunityDetailView(APIView):
    @extend_schema(responses=OpportunitySerializer)
    def get(self, request, opportunity_id):
        opp = selectors.get_opportunity(request.user, opportunity_id)
        return Response(OpportunitySerializer(opp, context={"request": request}).data)

    @extend_schema(request=OpportunityWriteSerializer, responses=OpportunitySerializer)
    def patch(self, request, opportunity_id):
        opp = selectors.get_opportunity(request.user, opportunity_id)
        ser = OpportunityWriteSerializer(opp, data=request.data, partial=True)
        ser.is_valid(raise_exception=True)
        data = dict(ser.validated_data)
        data.pop("community", None)  # a listing can't move between communities
        services.update_opportunity(request.user, opp, **data)
        return Response(_out(request, opp))

    @extend_schema(responses={204: None})
    def delete(self, request, opportunity_id):
        services.delete_opportunity(request.user, selectors.get_opportunity(request.user, opportunity_id))
        return Response(status=status.HTTP_204_NO_CONTENT)


def _open_toggle(is_open):
    @extend_schema(tags=TAGS, request=None, responses=OpportunitySerializer)
    class _View(APIView):
        def post(self, request, opportunity_id):
            opp = selectors.get_opportunity(request.user, opportunity_id)
            services.set_open(request.user, opp, is_open)
            return Response(_out(request, opp))

    _View.__name__ = "OpportunityReopenView" if is_open else "OpportunityCloseView"
    return _View


OpportunityCloseView = _open_toggle(False)
OpportunityReopenView = _open_toggle(True)


@extend_schema(tags=TAGS)
class OpportunitySaveView(APIView):
    @extend_schema(request=SaveSerializer, responses=OpportunitySerializer)
    def post(self, request, opportunity_id):
        opp = selectors.get_opportunity(request.user, opportunity_id)
        ser = SaveSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        services.save(request.user, opp, **ser.validated_data)
        return Response(_out(request, opp))

    @extend_schema(responses=OpportunitySerializer)
    def delete(self, request, opportunity_id):
        opp = selectors.get_opportunity(request.user, opportunity_id)
        services.unsave(request.user, opp)
        return Response(_out(request, opp))


@extend_schema(tags=TAGS)
class OpportunityRespondView(APIView):
    """Tell the organizer you're interested. Only they see your note."""

    throttle_scope = "opportunity_responses"

    @extend_schema(request=RespondSerializer, responses=OpportunitySerializer)
    def post(self, request, opportunity_id):
        opp = selectors.get_opportunity(request.user, opportunity_id)
        ser = RespondSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        services.respond(request.user, opp, ser.validated_data["message"])
        return Response(_out(request, opp))

    @extend_schema(responses=OpportunitySerializer, description="Withdraw your response.")
    def delete(self, request, opportunity_id):
        opp = selectors.get_opportunity(request.user, opportunity_id)
        services.withdraw(request.user, opp)
        return Response(_out(request, opp))

    def get_throttles(self):
        if self.request.method != "POST":
            self.throttle_scope = None
        return super().get_throttles()


@extend_schema(tags=TAGS)
class OpportunityResponsesView(generics.ListAPIView):
    """Organizer only: who responded, with their notes."""

    queryset = OpportunityResponse.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = OpportunityResponseSerializer

    def get_queryset(self):
        opp = selectors.get_opportunity(self.request.user, self.kwargs["opportunity_id"])
        if opp.organizer_id != self.request.user.pk:
            raise NotFound("Opportunity not found.")
        return opp.responses.filter(status=OpportunityResponse.Status.SENT, user__is_active=True).select_related("user")


@extend_schema(tags=TAGS)
class MyOpportunitiesView(generics.ListAPIView):
    """Listings you organize, in every state (including under review or removed)."""

    queryset = Opportunity.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = OpportunitySerializer

    def get_queryset(self):
        return selectors.visible_opportunities(self.request.user).filter(organizer=self.request.user)


@extend_schema(tags=TAGS)
class SavedOpportunitiesView(generics.ListAPIView):
    queryset = SavedOpportunity.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = SavedOpportunitySerializer

    def get_queryset(self):
        visible = selectors.visible_opportunities(self.request.user).values("pk")
        return SavedOpportunity.objects.filter(user=self.request.user, opportunity__in=visible).select_related(
            "opportunity__organizer", "opportunity__community"
        )


@extend_schema(tags=TAGS)
class MyResponsesView(generics.ListAPIView):
    queryset = OpportunityResponse.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = MyResponseSerializer

    def get_queryset(self):
        visible = selectors.visible_opportunities(self.request.user).values("pk")
        return OpportunityResponse.objects.filter(
            user=self.request.user, status=OpportunityResponse.Status.SENT, opportunity__in=visible
        ).select_related("opportunity__organizer", "opportunity__community")
