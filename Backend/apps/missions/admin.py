from django.contrib import admin

from .models import MissionEnrollment, MissionStep, MissionTemplate


class StepInline(admin.TabularInline):
    model = MissionStep
    extra = 0


@admin.register(MissionTemplate)
class MissionTemplateAdmin(admin.ModelAdmin):
    list_display = ("title", "slug", "category", "duration_days", "is_active", "position")
    list_filter = ("category", "is_active")
    prepopulated_fields = {"slug": ("title",)}
    inlines = [StepInline]


@admin.register(MissionEnrollment)
class MissionEnrollmentAdmin(admin.ModelAdmin):
    list_display = ("id", "user", "template", "status", "created_at", "due_at", "completed_at")
    list_filter = ("status",)
    raw_id_fields = ("user",)
