from django.contrib import admin, messages

from . import services
from .models import TwoFactorDevice


@admin.register(TwoFactorDevice)
class TwoFactorDeviceAdmin(admin.ModelAdmin):
    """Lists who has 2FA, and resets it for someone who lost their phone and recovery codes. Secrets are never shown."""

    list_display = ("user", "confirmed_at", "created_at")
    list_filter = ("confirmed_at",)
    search_fields = ("user__username", "user__email")
    fields = ("user", "confirmed_at", "created_at")
    readonly_fields = fields
    actions = ["reset"]

    def has_add_permission(self, request):
        return False

    def has_change_permission(self, request, obj=None):
        return False

    def has_delete_permission(self, request, obj=None):
        return False

    @admin.action(description="Reset two-factor (the person sets it up again)", permissions=["reset"])
    def reset(self, request, queryset):
        users = [device.user for device in queryset.select_related("user")]
        for user in users:
            services.disable(user, by_staff=True)
        messages.success(request, f"Reset two-factor for {len(users)} account(s).")

    def has_reset_permission(self, request):
        return request.user.is_superuser
