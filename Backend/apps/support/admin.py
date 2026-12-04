from django.contrib import admin

from . import services
from .models import ProblemReport


@admin.register(ProblemReport)
class ProblemReportAdmin(admin.ModelAdmin):
    list_display = ("created_at", "category", "status", "user", "app_version", "device_model")
    list_filter = ("status", "category")
    raw_id_fields = ("user",)
    readonly_fields = ("user", "category", "description", "screenshot", "app_version", "device_model", "os_version")
    actions = ["close_reports"]

    @admin.action(description="Close selected reports")
    def close_reports(self, request, queryset):
        for report in queryset:
            services.close(report)
