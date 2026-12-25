import re

from drf_spectacular.utils import extend_schema_field
from rest_framework import serializers

from apps.accounts.serializers import UserSummarySerializer
from common.tags import TagListField

from .models import Community, CommunityComment, CommunityPost, Membership, ModLogEntry

SLUG_RE = re.compile(r"^[a-z0-9](?:[a-z0-9-]{1,48}[a-z0-9])$")
RESERVED_SLUGS = {"new", "mine", "search", "admin", "vyra", "moderation", "settings"}


class ViewerMembershipSerializer(serializers.Serializer):
    role = serializers.ChoiceField(choices=Membership.Role.choices)
    status = serializers.ChoiceField(choices=Membership.Status.choices)


class CommunitySerializer(serializers.ModelSerializer):
    created_by = UserSummarySerializer(read_only=True, allow_null=True)
    viewer_membership = serializers.SerializerMethodField()

    class Meta:
        model = Community
        fields = (
            "id",
            "slug",
            "name",
            "description",
            "rules",
            "topics",
            "visibility",
            "member_count",
            "created_by",
            "created_at",
            "viewer_membership",
        )
        read_only_fields = fields

    @extend_schema_field(ViewerMembershipSerializer(allow_null=True))
    def get_viewer_membership(self, obj):
        status = getattr(obj, "viewer_status", None)
        return {"role": obj.viewer_role, "status": status} if status else None


class CommunityWriteSerializer(serializers.ModelSerializer):
    topics = TagListField()

    class Meta:
        model = Community
        fields = ("slug", "name", "description", "rules", "topics", "visibility")
        # The form is checked below, and create_community says when an address is taken.
        extra_kwargs = {"slug": {"validators": []}}

    def validate_slug(self, value):
        value = value.lower()
        if not SLUG_RE.match(value) or value in RESERVED_SLUGS:
            raise serializers.ValidationError("Use 3-50 lowercase letters, numbers and single dashes.")
        return value


class CommunityUpdateSerializer(CommunityWriteSerializer):
    class Meta(CommunityWriteSerializer.Meta):
        fields = ("name", "description", "rules", "topics", "visibility")


class CommunityMemberSerializer(serializers.ModelSerializer):
    user = UserSummarySerializer(read_only=True)
    joined_at = serializers.DateTimeField(source="created_at", read_only=True)

    class Meta:
        model = Membership
        fields = ("user", "role", "status", "joined_at")
        read_only_fields = fields


class BannedCommunityMemberSerializer(CommunityMemberSerializer):
    class Meta(CommunityMemberSerializer.Meta):
        fields = (*CommunityMemberSerializer.Meta.fields, "ban_reason")
        read_only_fields = fields


ASSIGNABLE_ROLES = [c for c in Membership.Role.choices if c[0] != Membership.Role.OWNER]


class RoleSerializer(serializers.Serializer):
    role = serializers.ChoiceField(choices=ASSIGNABLE_ROLES)


class RemoveMemberSerializer(serializers.Serializer):
    ban = serializers.BooleanField(default=False)
    reason = serializers.CharField(max_length=200, required=False, allow_blank=True, default="")


class TransferSerializer(serializers.Serializer):
    username = serializers.CharField()


class ReasonSerializer(serializers.Serializer):
    reason = serializers.CharField(max_length=200, required=False, allow_blank=True, default="")


class CommunitySummarySerializer(serializers.ModelSerializer):
    class Meta:
        model = Community
        fields = ("id", "slug", "name", "visibility")
        read_only_fields = fields


class CommunityPostSerializer(serializers.ModelSerializer):
    author = UserSummarySerializer(read_only=True)
    community = CommunitySummarySerializer(read_only=True)
    is_removed = serializers.SerializerMethodField()

    class Meta:
        model = CommunityPost
        fields = (
            "id",
            "community",
            "author",
            "body",
            "link_url",
            "is_pinned",
            "comment_count",
            "created_at",
            "edited_at",
            "is_removed",
            "removal_reason",
        )
        read_only_fields = fields

    def get_is_removed(self, obj) -> bool:
        return obj.removed_at is not None


class CommunityPostWriteSerializer(serializers.ModelSerializer):
    link_url = serializers.URLField(max_length=500, required=False, allow_blank=True)

    class Meta:
        model = CommunityPost
        fields = ("body", "link_url")

    def validate_body(self, value):
        if not value.strip():
            raise serializers.ValidationError("Write something first.")
        return value.strip()


class CommunityCommentSerializer(serializers.ModelSerializer):
    author = UserSummarySerializer(read_only=True)
    post_id = serializers.UUIDField(read_only=True)

    class Meta:
        model = CommunityComment
        fields = ("id", "post_id", "author", "body", "created_at")
        read_only_fields = fields


class CommunityCommentWriteSerializer(serializers.Serializer):
    body = serializers.CharField(max_length=1000)

    def validate_body(self, value):
        if not value.strip():
            raise serializers.ValidationError("Write something first.")
        return value.strip()


class ModLogEntrySerializer(serializers.ModelSerializer):
    actor = UserSummarySerializer(read_only=True, allow_null=True)
    target_user = UserSummarySerializer(read_only=True, allow_null=True)

    class Meta:
        model = ModLogEntry
        fields = ("id", "action", "actor", "target_user", "target_id", "reason", "details", "created_at")
        read_only_fields = fields
