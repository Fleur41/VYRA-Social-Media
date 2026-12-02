from django.contrib import admin

from .models import AuriAction, AuriMessage, AuriUsageDay

# Conversation text is private: admin lists metadata, feedback and reports only.


@admin.register(AuriMessage)
class AuriMessageAdmin(admin.ModelAdmin):
    list_display = ("id", "role", "status", "feedback", "model", "input_tokens", "output_tokens", "created_at")
    list_filter = ("feedback", "status", "role")
    exclude = ("content",)
    readonly_fields = ("session", "role", "status", "provider", "model", "input_tokens", "output_tokens", "request_id")


@admin.register(AuriAction)
class AuriActionAdmin(admin.ModelAdmin):
    list_display = ("id", "user", "kind", "status", "created_at", "decided_at")
    list_filter = ("kind", "status")
    raw_id_fields = ("user", "session", "message")


@admin.register(AuriUsageDay)
class AuriUsageDayAdmin(admin.ModelAdmin):
    list_display = ("user", "day", "requests", "input_tokens", "output_tokens")
    list_filter = ("day",)
    raw_id_fields = ("user",)
