from django.contrib import admin

from .models import DataExport


@admin.register(DataExport)
class DataExportAdmin(admin.ModelAdmin):
    """Status only: staff can't download someone's archive from the admin."""

    list_display = ("id", "user", "status", "size_bytes", "created_at", "expires_at")
    list_filter = ("status",)
    raw_id_fields = ("user",)
    exclude = ("file",)
