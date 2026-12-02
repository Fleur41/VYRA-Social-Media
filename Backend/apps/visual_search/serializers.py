from rest_framework import serializers

from apps.posts.serializers import PostSerializer


class ImageQuerySerializer(serializers.Serializer):
    image = serializers.ImageField(help_text="Processed in memory and not stored.")


class SimilarResultSerializer(serializers.Serializer):
    similarity = serializers.FloatField()
    matched_media_id = serializers.UUIDField()
    post = PostSerializer()


class SimilarResponseSerializer(serializers.Serializer):
    results = SimilarResultSerializer(many=True)
    related_hashtags = serializers.ListField(child=serializers.CharField())
    privacy_notice = serializers.CharField()
