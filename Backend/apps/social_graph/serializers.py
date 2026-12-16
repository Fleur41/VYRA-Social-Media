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
