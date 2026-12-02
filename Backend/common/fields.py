from drf_spectacular.types import OpenApiTypes
from drf_spectacular.utils import extend_schema_field
from rest_framework import serializers


def absolute_media_url(request, file_field):
    if not file_field:
        return None
    url = file_field.url  # signed & expiring when S3 private storage is enabled
    if url.startswith("http") or request is None:
        return url
    return request.build_absolute_uri(url)


@extend_schema_field(OpenApiTypes.URI)
class MediaURLField(serializers.Field):
    """Read-only absolute URL for a File/ImageField (null when empty)."""

    def __init__(self, **kwargs):
        kwargs["read_only"] = True
        super().__init__(**kwargs)

    def to_representation(self, value):
        return absolute_media_url(self.context.get("request"), value)
