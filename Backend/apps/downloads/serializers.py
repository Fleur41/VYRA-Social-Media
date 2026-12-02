from rest_framework import serializers


class DownloadItemSerializer(serializers.Serializer):
    media_id = serializers.UUIDField(allow_null=True)
    media_type = serializers.CharField()
    url = serializers.URLField()
    filename = serializers.CharField()


class DownloadLinkSerializer(serializers.Serializer):
    items = DownloadItemSerializer(many=True)
    expires_in = serializers.IntegerField(help_text="Seconds until the links stop working.")
    attribution = serializers.CharField(help_text="Credit to show/keep with the downloaded file.")


class PostActionSerializer(serializers.Serializer):
    action = serializers.ChoiceField(
        choices=[
            "save",
            "download_media",
            "download_audio",
            "translate_caption",
            "find_similar",
            "share",
            "report",
            "not_interested",
        ]
    )
    enabled = serializers.BooleanField()
    reason = serializers.CharField(allow_null=True)
