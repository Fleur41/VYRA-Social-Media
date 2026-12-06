from django.contrib import admin

from .models import SocialIdentity


@admin.register(SocialIdentity)
class SocialIdentityAdmin(admin.ModelAdmin):
    list_display = ("user", "provider", "created_at", "last_used_at")
    list_filter = ("provider",)
    search_fields = ("user__username",)
    raw_id_fields = ("user",)
    readonly_fields = ("subject", "email", "created_at", "last_used_at")
