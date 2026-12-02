from django.contrib import admin

from .models import DownloadEvent


@admin.register(DownloadEvent)
class DownloadEventAdmin(admin.ModelAdmin):
    list_display = ("user", "kind", "post", "audio", "created_at")
    list_filter = ("kind",)
    raw_id_fields = ("user", "post", "audio")
