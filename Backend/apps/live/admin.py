from django.contrib import admin

from .models import LiveComment, LiveSession, LiveViewer


@admin.register(LiveSession)
class LiveSessionAdmin(admin.ModelAdmin):
    list_display = ("title", "host", "audience", "status", "started_at", "ended_at", "peak_viewers")
    list_filter = ("status", "audience", "end_reason")
    raw_id_fields = ("host", "community")
    readonly_fields = ("room_name",)


@admin.register(LiveViewer)
class LiveViewerAdmin(admin.ModelAdmin):
    list_display = ("session", "user", "created_at", "left_at", "is_removed")
    raw_id_fields = ("session", "user")


@admin.register(LiveComment)
class LiveCommentAdmin(admin.ModelAdmin):
    list_display = ("session", "author", "created_at", "removed_at")
    raw_id_fields = ("session", "author")
