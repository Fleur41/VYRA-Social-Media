from django.contrib import admin

from .models import Opportunity, OpportunityResponse, SavedOpportunity


@admin.register(Opportunity)
class OpportunityAdmin(admin.ModelAdmin):
    list_display = ("title", "kind", "organizer", "status", "review_flags", "starts_at", "created_at")
    list_filter = ("status", "kind", "location_type", "is_paid")
    search_fields = ("title",)
    raw_id_fields = ("organizer", "community")
    actions = ["approve", "remove"]

    @admin.action(description="Approve (publish) held listings")
    def approve(self, request, queryset):
        queryset.filter(status=Opportunity.Status.UNDER_REVIEW).update(status=Opportunity.Status.OPEN)

    @admin.action(description="Remove listings")
    def remove(self, request, queryset):
        queryset.update(status=Opportunity.Status.REMOVED, removal_reason="Removed by moderators.")


@admin.register(OpportunityResponse)
class OpportunityResponseAdmin(admin.ModelAdmin):
    list_display = ("opportunity", "user", "status", "created_at")
    raw_id_fields = ("opportunity", "user")
    exclude = ("message",)  # the note is between the person and the organizer


@admin.register(SavedOpportunity)
class SavedOpportunityAdmin(admin.ModelAdmin):
    list_display = ("opportunity", "user", "remind", "reminded_at")
    raw_id_fields = ("opportunity", "user")
