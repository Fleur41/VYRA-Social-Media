from django.contrib import admin

from .models import DailyMetric


@admin.register(DailyMetric)
class DailyMetricAdmin(admin.ModelAdmin):
    """Read-only: totals come from the roll-up and the live counters, never from hand edits."""

    list_display = ("date", "metric", "dimension", "value", "updated_at")
    list_filter = ("metric",)
    date_hierarchy = "date"
    search_fields = ("metric",)

    def has_add_permission(self, request):
        return False

    def has_change_permission(self, request, obj=None):
        return False

    def has_delete_permission(self, request, obj=None):
        return False
