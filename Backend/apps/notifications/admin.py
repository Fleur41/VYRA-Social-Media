from django.contrib import admin

from .models import Notification


@admin.register(Notification)
class NotificationAdmin(admin.ModelAdmin):
    list_display = ("recipient", "actor", "verb", "is_read", "created_at")
    list_filter = ("verb", "is_read")
    raw_id_fields = ("recipient", "actor", "post", "comment")
