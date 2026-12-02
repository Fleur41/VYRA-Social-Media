from django.contrib import admin

from .models import CallParticipant, CallSession


class ParticipantInline(admin.TabularInline):
    model = CallParticipant
    extra = 0
    raw_id_fields = ("user",)


@admin.register(CallSession)
class CallSessionAdmin(admin.ModelAdmin):
    list_display = ("id", "kind", "status", "initiator", "created_at", "answered_at", "ended_at")
    list_filter = ("kind", "status")
    inlines = [ParticipantInline]
