from rest_framework import serializers

from apps.accounts.serializers import UserSummarySerializer
from apps.social_graph.selectors import FOLLOW_STATES


class FollowStatusSerializer(serializers.Serializer):
    follow_status = serializers.ChoiceField(choices=FOLLOW_STATES)


def edge_serializer(user_attr):
    class _EdgeSerializer(serializers.Serializer):
        user = UserSummarySerializer(source=user_attr)
        since = serializers.DateTimeField(source="created_at")

    _EdgeSerializer.__name__ = f"Edge{''.join(p.capitalize() for p in user_attr.split('_'))}Serializer"
    return _EdgeSerializer


def profile_edge_serializer(user_attr):
    """An edge in someone's followers or following, with whether the viewer follows that person.

    The view works the statuses out for the whole page at once and passes them in the context.
    """
    base = edge_serializer(user_attr)

    class _ProfileEdgeSerializer(base):
        follow_status = serializers.SerializerMethodField()

        def get_follow_status(self, edge) -> str:
            return self.context.get("follow_statuses", {}).get(getattr(edge, f"{user_attr}_id"), "none")

    _ProfileEdgeSerializer.__name__ = base.__name__.replace("Edge", "ProfileEdge", 1)
    return _ProfileEdgeSerializer
