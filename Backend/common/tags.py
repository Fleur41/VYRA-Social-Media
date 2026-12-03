"""Topic tags stored as a JSON list of lowercase slugs (communities, opportunities)."""

import re

from django.db import connection
from rest_framework import serializers

TAG_RE = re.compile(r"^[a-z0-9][a-z0-9_-]{0,29}$")


class TagListField(serializers.ListField):
    """Up to `max_length` tags; lowercased, de-duplicated, each 1-30 chars of a-z, 0-9, '-' or '_'."""

    def __init__(self, **kwargs):
        kwargs.setdefault("max_length", 5)
        kwargs.setdefault("required", False)
        super().__init__(child=serializers.CharField(max_length=30), **kwargs)

    def to_internal_value(self, data):
        tags = []
        for raw in super().to_internal_value(data):
            tag = raw.strip().lower().lstrip("#")
            if not TAG_RE.match(tag):
                raise serializers.ValidationError(f"'{raw}' isn't a valid topic (letters, numbers, '-' and '_').")
            if tag not in tags:
                tags.append(tag)
        return tags


def filter_by_tag(qs, field, tag):
    """Rows whose JSON tag list contains `tag` (containment on Postgres, a quoted match elsewhere)."""
    tag = tag.strip().lower().lstrip("#")
    if connection.vendor == "postgresql":
        return qs.filter(**{f"{field}__contains": [tag]})
    return qs.filter(**{f"{field}__icontains": f'"{tag}"'})
