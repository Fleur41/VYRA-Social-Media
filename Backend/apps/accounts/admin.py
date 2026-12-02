from django.contrib import admin
from django.contrib.auth.admin import UserAdmin as BaseUserAdmin

from .models import SecurityEvent, User, UserSettings


@admin.register(User)
class UserAdmin(BaseUserAdmin):
    list_display = ("username", "email", "display_name", "is_private", "is_verified", "is_active", "date_joined")
    list_filter = ("is_private", "is_verified", "is_active", "is_staff")
    search_fields = ("username", "email", "display_name")
    ordering = ("-date_joined",)
    fieldsets = BaseUserAdmin.fieldsets + (
        (
            "VYRA profile",
            {
                "fields": (
                    "display_name",
                    "bio",
                    "website",
                    "location",
                    "avatar",
                    "is_private",
                    "is_verified",
                    "email_verified",
                )
            },
        ),
    )


@admin.register(UserSettings)
class UserSettingsAdmin(admin.ModelAdmin):
    list_display = ("user", "theme", "app_language", "translation_target_language", "personalization_enabled")
    raw_id_fields = ("user",)


@admin.register(SecurityEvent)
class SecurityEventAdmin(admin.ModelAdmin):
    list_display = ("user", "event_type", "ip_address", "created_at")
    list_filter = ("event_type",)
    raw_id_fields = ("user",)
    readonly_fields = ("user", "event_type", "ip_address", "user_agent", "created_at")
