from rest_framework import serializers

from .models import DataExport
from .signing import download_url, link_ttl


class ExportRequestSerializer(serializers.Serializer):
    password = serializers.CharField(write_only=True, style={"input_type": "password"})

    def validate_password(self, value):
        if not self.context["request"].user.check_password(value):
            raise serializers.ValidationError("Incorrect password.")
        return value


class DataExportSerializer(serializers.ModelSerializer):
    download_url = serializers.SerializerMethodField()
    link_expires_in = serializers.SerializerMethodField()

    class Meta:
        model = DataExport
        fields = (
            "id",
            "status",
            "size_bytes",
            "created_at",
            "completed_at",
            "expires_at",
            "download_url",
            "link_expires_in",
        )
        read_only_fields = fields

    def get_download_url(self, obj) -> str | None:
        if obj.status != DataExport.Status.READY or not obj.file:
            return None
        return download_url(self.context["request"], obj)

    def get_link_expires_in(self, obj) -> int | None:
        return link_ttl() if obj.status == DataExport.Status.READY else None
