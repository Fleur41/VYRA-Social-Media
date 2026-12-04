from rest_framework import serializers

from .models import PostShare, Source


class RecordViewsSerializer(serializers.Serializer):
    post_ids = serializers.ListField(child=serializers.UUIDField(), min_length=1, max_length=50)
    source = serializers.ChoiceField(choices=Source.choices, default=Source.OTHER)


class RecordViewsResultSerializer(serializers.Serializer):
    counted = serializers.IntegerField(help_text="New views counted (repeat views and your own posts don't count)")


class ShareSerializer(serializers.Serializer):
    channel = serializers.ChoiceField(
        choices=[PostShare.Channel.EXTERNAL, PostShare.Channel.COPY_LINK],
        help_text="Sending in a VYRA chat is counted automatically",
    )


class ShareResultSerializer(serializers.Serializer):
    share_url = serializers.CharField(help_text="Opens the post in VYRA; people still need permission to see it")


class PostInsightsSerializer(serializers.Serializer):
    view_count = serializers.IntegerField()
    like_count = serializers.IntegerField()
    comment_count = serializers.IntegerField()
    repost_count = serializers.IntegerField()
    save_count = serializers.IntegerField()
    share_count = serializers.IntegerField()
    shares_by_channel = serializers.DictField(child=serializers.IntegerField())
    recent_views_by_source = serializers.DictField(child=serializers.IntegerField())
    recent_views_from_followers = serializers.IntegerField()
    recent_window_days = serializers.IntegerField()
