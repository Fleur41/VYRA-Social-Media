from django.contrib import admin
from django.utils import timezone

from .models import Report


@admin.register(Report)
class ReportAdmin(admin.ModelAdmin):
    list_display = ("id", "reason", "status", "reporter", "reported_user", "created_at")
    list_filter = ("status", "reason")
    raw_id_fields = ("reporter", "post", "comment", "reported_user", "resolved_by")
    actions = ["mark_actioned", "mark_dismissed"]

    def _resolve(self, request, queryset, new_status):
        queryset.update(status=new_status, resolved_at=timezone.now(), resolved_by=request.user)

    @admin.action(description="Mark as actioned")
    def mark_actioned(self, request, queryset):
        self._resolve(request, queryset, Report.Status.ACTIONED)

    @admin.action(description="Mark as dismissed")
    def mark_dismissed(self, request, queryset):
        self._resolve(request, queryset, Report.Status.DISMISSED)
