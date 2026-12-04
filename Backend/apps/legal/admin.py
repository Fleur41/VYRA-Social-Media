from django.contrib import admin

from .models import Acceptance, LegalDocument


@admin.register(LegalDocument)
class LegalDocumentAdmin(admin.ModelAdmin):
    list_display = ("kind", "version", "title", "requires_acceptance", "published_at")
    list_filter = ("kind", "requires_acceptance")


@admin.register(Acceptance)
class AcceptanceAdmin(admin.ModelAdmin):
    list_display = ("user", "document", "accepted_at")
    raw_id_fields = ("user", "document")
    list_filter = ("document",)

    def has_change_permission(self, request, obj=None):
        return False  # proof of acceptance isn't edited
