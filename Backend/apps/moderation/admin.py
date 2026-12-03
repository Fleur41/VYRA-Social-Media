from django.contrib import admin

from .models import Appeal, ModerationAction, Report


@admin.register(Report)
class ReportAdmin(admin.ModelAdmin):
    """Day-to-day review happens in the moderation queue API; the admin is for oversight."""

    list_display = ("id", "target_type", "reason", "status", "is_automatic", "reported_user", "created_at")
    list_filter = ("status", "reason", "target_type", "is_automatic")
    raw_id_fields = (
        "reporter",
        "post",
        "comment",
        "reported_user",
        "community",
        "community_post",
        "community_comment",
        "live_session",
        "live_comment",
        "opportunity",
        "auri_message",
        "assigned_to",
        "resolved_by",
    )


@admin.register(ModerationAction)
class ModerationActionAdmin(admin.ModelAdmin):
    list_display = ("id", "kind", "target_user", "reason", "moderator", "expires_at", "reversed_at", "created_at")
    list_filter = ("kind", "reason")
    raw_id_fields = ("report", "moderator", "target_user", "reversed_by")


@admin.register(Appeal)
class AppealAdmin(admin.ModelAdmin):
    list_display = ("id", "user", "status", "decided_by", "created_at", "decided_at")
    list_filter = ("status",)
    raw_id_fields = ("action", "user", "decided_by")
