from django.conf import settings
from drf_spectacular.utils import extend_schema_field
from rest_framework import serializers

from apps.accounts.serializers import UserSummarySerializer
from apps.tagging.serializers import (
    MentionSerializer,
    PostTagSerializer,
    TagInputSerializer,
    visible_mentions,
    visible_tags,
)
from common.fields import MediaURLField

from .models import MediaRendition, Post, PostMedia


class RenditionSerializer(serializers.ModelSerializer):
    url = MediaURLField(source="file")

    class Meta:
        model = MediaRendition
        fields = ("label", "url", "width", "height", "size")
        read_only_fields = fields


class MediaSerializer(serializers.ModelSerializer):
    url = MediaURLField(source="file")
    thumbnail_url = MediaURLField(source="thumbnail")
    renditions = RenditionSerializer(many=True, read_only=True, help_text="Smaller versions of a video, largest first")

    class Meta:
        model = PostMedia
        fields = (
            "id",
            "url",
            "thumbnail_url",
            "media_type",
            "alt_text",
            "position",
            "width",
            "height",
            "duration_seconds",
            "has_audio",
            "processing_status",
            "processing_error",
            "renditions",
        )
        read_only_fields = fields


class MediaAltTextSerializer(serializers.Serializer):
    alt_text = serializers.CharField(max_length=500, allow_blank=True)


class MediaUploadSerializer(serializers.Serializer):
    file = serializers.FileField()
    alt_text = serializers.CharField(max_length=500, required=False, allow_blank=True, default="")


class OriginalPostSerializer(serializers.ModelSerializer):
    """The attributed original inside a repost."""

    author = UserSummarySerializer(read_only=True)
    media = MediaSerializer(many=True, read_only=True)

    class Meta:
        model = Post
        fields = ("id", "author", "caption", "media", "created_at")
        read_only_fields = fields


class PostSerializer(serializers.ModelSerializer):
    author = UserSummarySerializer(read_only=True)
    media = MediaSerializer(many=True, read_only=True)
    repost_of = OriginalPostSerializer(read_only=True, allow_null=True)
    hashtags = serializers.SerializerMethodField()
    viewer_has_liked = serializers.SerializerMethodField()
    viewer_has_saved = serializers.SerializerMethodField()
    viewer_has_reposted = serializers.SerializerMethodField()
    can_repost = serializers.SerializerMethodField(help_text="Public posts of public accounts, not your own")
    viewer_follows_author = serializers.SerializerMethodField()
    is_own = serializers.SerializerMethodField()
    mentions = serializers.SerializerMethodField()
    tags = serializers.SerializerMethodField()
    view_count = serializers.SerializerMethodField(help_text="Reels: everyone. Posts: the author only (else null)")
    share_count = serializers.SerializerMethodField(help_text="The author only (else null)")
    liked_by = serializers.SerializerMethodField(
        help_text='Up to 2 people you follow who liked this, newest first: "Liked by @a, @b and N others"'
    )

    class Meta:
        model = Post
        fields = (
            "id",
            "kind",
            "author",
            "caption",
            "mentions",
            "tags",
            "media",
            "repost_of",
            "hashtags",
            "visibility",
            "comments_enabled",
            "allow_downloads",
            "location_name",
            "is_archived",
            "like_count",
            "liked_by",
            "comment_count",
            "repost_count",
            "view_count",
            "share_count",
            "viewer_has_liked",
            "viewer_has_saved",
            "viewer_has_reposted",
            "can_repost",
            "viewer_follows_author",
            "is_own",
            "edited_at",
            "created_at",
        )
        read_only_fields = fields

    def get_hashtags(self, obj) -> list[str]:
        from .services import extract_hashtags

        return extract_hashtags(obj.caption)

    @extend_schema_field(MentionSerializer(many=True))
    def get_mentions(self, obj):
        return MentionSerializer(visible_mentions(obj, self.context), many=True).data

    @extend_schema_field(PostTagSerializer(many=True))
    def get_tags(self, obj):
        return PostTagSerializer(visible_tags(obj, self.context), many=True, context=self.context).data

    @extend_schema_field(UserSummarySerializer(many=True))
    def get_liked_by(self, obj):
        users = liked_by_preview(self, obj)
        return UserSummarySerializer(users, many=True, context=self.context).data

    def get_view_count(self, obj) -> int | None:
        # Reel views are public (like plays); post views are the author's insight.
        return obj.view_count if obj.kind == Post.Kind.REEL or self.get_is_own(obj) else None

    def get_share_count(self, obj) -> int | None:
        return obj.share_count if self.get_is_own(obj) else None

    def get_viewer_has_liked(self, obj) -> bool:
        return bool(getattr(obj, "viewer_has_liked", False))

    def get_viewer_has_saved(self, obj) -> bool:
        return bool(getattr(obj, "viewer_has_saved", False))

    def get_viewer_has_reposted(self, obj) -> bool:
        return bool(getattr(obj, "viewer_has_reposted", False))

    def get_can_repost(self, obj) -> bool:
        """The same rule as services.repost: a repost reposts its original."""
        request = self.context.get("request")
        original = obj.repost_of or obj
        return (
            original.visibility == Post.Visibility.PUBLIC
            and not original.author.is_private
            and request is not None
            and original.author_id != request.user.pk
        )

    def get_viewer_follows_author(self, obj) -> bool:
        return bool(getattr(obj, "viewer_follows_author", False))

    def get_is_own(self, obj) -> bool:
        return obj.author_id == self.context["request"].user.pk


LIKED_BY_PREVIEW = 2


def liked_by_preview(serializer, obj):
    """
    People the viewer follows who liked `obj`. Looked up once for the whole page: the first
    item computes it for every post in the list it belongs to and caches it in the context.
    """
    from apps.interactions.models import Like
    from apps.social_graph.selectors import blocked_user_ids, following_ids

    context = serializer.context
    cache = context.setdefault("_liked_by", {})
    if obj.pk not in cache:
        request = context.get("request")
        viewer = getattr(request, "user", None)
        parent = serializer.parent
        siblings = parent.instance if isinstance(parent, serializers.ListSerializer) else None
        posts = list(siblings) if siblings is not None else [obj]
        ids = [p.pk for p in posts if p.pk not in cache] or [obj.pk]
        for pk in ids:
            cache[pk] = []
        if viewer is not None and viewer.is_authenticated:
            likes = (
                Like.objects.filter(post_id__in=ids, user_id__in=following_ids(viewer), user__is_active=True)
                .exclude(user_id__in=blocked_user_ids(viewer))
                .select_related("user")
                .order_by("-created_at")
            )
            for like in likes:
                bucket = cache.setdefault(like.post_id, [])
                if len(bucket) < LIKED_BY_PREVIEW:
                    bucket.append(like.user)
    return cache.get(obj.pk, [])


class PostCreateSerializer(serializers.ModelSerializer):
    media_ids = serializers.ListField(
        child=serializers.UUIDField(), required=False, default=list, max_length=settings.MAX_MEDIA_PER_POST
    )

    tags = TagInputSerializer(many=True, required=False, max_length=20, help_text="People to tag")
    client_id = serializers.CharField(
        max_length=64,
        required=False,
        allow_blank=True,
        default="",
        help_text="Chosen by the app; the same id again returns what was made the first time",
    )

    class Meta:
        model = Post
        fields = (
            "caption",
            "media_ids",
            "tags",
            "visibility",
            "comments_enabled",
            "allow_downloads",
            "location_name",
            "client_id",
        )


class PostUpdateSerializer(serializers.ModelSerializer):
    tags = TagInputSerializer(many=True, required=False, max_length=20, help_text="Replaces the tagged people")
    media_ids = serializers.ListField(
        child=serializers.UUIDField(),
        required=False,
        max_length=settings.MAX_MEDIA_PER_POST,
        help_text="Everything the post shows from now on, in order: its own media and new uploads. "
        "Media left out is deleted. Not for reels and reposts.",
    )

    class Meta:
        model = Post
        fields = (
            "caption",
            "media_ids",
            "tags",
            "visibility",
            "comments_enabled",
            "allow_downloads",
            "location_name",
            "is_archived",
        )


class RepostSerializer(serializers.Serializer):
    caption = serializers.CharField(max_length=2200, required=False, allow_blank=True, default="")
