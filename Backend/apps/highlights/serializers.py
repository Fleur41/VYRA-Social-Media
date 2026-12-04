from rest_framework import serializers

from apps.stories.serializers import StorySerializer
from common.fields import absolute_media_url

from .models import Highlight


class HighlightSerializer(serializers.ModelSerializer):
    """A profile highlight circle. `story_count` and the cover only count stories you may see."""

    cover_url = serializers.SerializerMethodField()
    cover_media_type = serializers.SerializerMethodField()
    story_count = serializers.SerializerMethodField()

    class Meta:
        model = Highlight
        fields = ("id", "title", "cover_url", "cover_media_type", "story_count", "position", "created_at")
        read_only_fields = fields

    def _items(self, obj):
        return self.context["visible_items"](obj)

    def _cover(self, obj):
        items = self._items(obj)
        visible = {i.story_id: i.story for i in items}
        if obj.cover_id in visible:
            return visible[obj.cover_id]
        return items[0].story if items else None

    def get_cover_url(self, obj) -> str | None:
        story = self._cover(obj)
        return absolute_media_url(self.context.get("request"), story.media) if story else None

    def get_cover_media_type(self, obj) -> str | None:
        story = self._cover(obj)
        return story.media_type if story else None

    def get_story_count(self, obj) -> int:
        return len(self._items(obj))


class HighlightDetailSerializer(HighlightSerializer):
    stories = serializers.SerializerMethodField()

    class Meta(HighlightSerializer.Meta):
        fields = HighlightSerializer.Meta.fields + ("stories",)
        read_only_fields = fields

    def get_stories(self, obj) -> list[dict]:
        stories = [i.story for i in self._items(obj)]
        return StorySerializer(stories, many=True, context=self.context).data


class HighlightCreateSerializer(serializers.Serializer):
    title = serializers.CharField(max_length=30)
    story_ids = serializers.ListField(child=serializers.UUIDField(), min_length=1, max_length=100)
    cover_story_id = serializers.UUIDField(required=False, allow_null=True)


class HighlightUpdateSerializer(serializers.Serializer):
    title = serializers.CharField(max_length=30, required=False)
    story_ids = serializers.ListField(
        child=serializers.UUIDField(), min_length=1, max_length=100, required=False, help_text="Full new order"
    )
    cover_story_id = serializers.UUIDField(required=False)
    position = serializers.IntegerField(min_value=0, required=False)


class StoryIdsSerializer(serializers.Serializer):
    story_ids = serializers.ListField(child=serializers.UUIDField(), min_length=1, max_length=100)
