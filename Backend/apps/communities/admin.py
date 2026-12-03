from django.contrib import admin

from .models import Community, CommunityComment, CommunityPost, Membership, ModLogEntry


@admin.register(Community)
class CommunityAdmin(admin.ModelAdmin):
    list_display = ("slug", "name", "visibility", "member_count", "is_suspended", "created_at")
    list_filter = ("visibility", "is_suspended")
    search_fields = ("slug", "name")
    raw_id_fields = ("created_by",)


@admin.register(Membership)
class MembershipAdmin(admin.ModelAdmin):
    list_display = ("community", "user", "role", "status", "created_at")
    list_filter = ("role", "status")
    raw_id_fields = ("community", "user")


@admin.register(CommunityPost)
class CommunityPostAdmin(admin.ModelAdmin):
    list_display = ("id", "community", "author", "is_pinned", "removed_at", "created_at")
    list_filter = ("is_pinned",)
    raw_id_fields = ("community", "author", "removed_by")


@admin.register(CommunityComment)
class CommunityCommentAdmin(admin.ModelAdmin):
    list_display = ("id", "post", "author", "removed_at", "created_at")
    raw_id_fields = ("post", "author", "removed_by")


@admin.register(ModLogEntry)
class ModLogEntryAdmin(admin.ModelAdmin):
    list_display = ("community", "action", "actor", "target_user", "created_at")
    list_filter = ("action",)
    raw_id_fields = ("community", "actor", "target_user")
