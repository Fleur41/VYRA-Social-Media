from django.contrib import admin

from .models import Story, StoryReaction, StoryView


@admin.register(Story)
class StoryAdmin(admin.ModelAdmin):
    list_display = ("id", "author", "media_type", "audience", "view_count", "created_at", "expires_at")
    list_filter = ("media_type", "audience")
    raw_id_fields = ("author",)


admin.site.register(StoryView)
admin.site.register(StoryReaction)
