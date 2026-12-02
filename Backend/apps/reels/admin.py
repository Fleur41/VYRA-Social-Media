from django.contrib import admin

from .models import Audio, ReelAudio


@admin.register(Audio)
class AudioAdmin(admin.ModelAdmin):
    list_display = ("title", "creator", "is_original", "allow_reuse", "allow_download", "use_count", "created_at")
    list_filter = ("is_original", "allow_reuse", "allow_download")
    search_fields = ("title", "creator__username")
    raw_id_fields = ("creator", "original_reel")


admin.site.register(ReelAudio)
