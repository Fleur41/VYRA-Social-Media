from django.contrib import admin

from .checks import forget_blocked_terms
from .models import BlockedTerm, SpamSignal


@admin.register(BlockedTerm)
class BlockedTermAdmin(admin.ModelAdmin):
    list_display = ("term", "is_active", "note", "updated_at")
    list_filter = ("is_active",)
    search_fields = ("term",)

    def save_model(self, request, obj, form, change):
        super().save_model(request, obj, form, change)
        forget_blocked_terms()

    def delete_model(self, request, obj):
        super().delete_model(request, obj)
        forget_blocked_terms()


@admin.register(SpamSignal)
class SpamSignalAdmin(admin.ModelAdmin):
    list_display = ("user", "surface", "rule", "created_at")
    list_filter = ("rule", "surface")
    search_fields = ("user__username",)
    raw_id_fields = ("user",)
    readonly_fields = ("user", "surface", "rule", "created_at")

    def has_add_permission(self, request):
        return False
