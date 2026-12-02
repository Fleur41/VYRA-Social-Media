from rest_framework import serializers

from apps.accounts.serializers import UserSummarySerializer


class FollowStatusSerializer(serializers.Serializer):
    follow_status = serializers.ChoiceField(choices=["none", "pending", "following"])


def edge_serializer(user_attr):
    class _EdgeSerializer(serializers.Serializer):
        user = UserSummarySerializer(source=user_attr)
        since = serializers.DateTimeField(source="created_at")

    _EdgeSerializer.__name__ = f"Edge{''.join(p.capitalize() for p in user_attr.split('_'))}Serializer"
    return _EdgeSerializer
