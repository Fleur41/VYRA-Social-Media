from django.contrib import admin

from .models import Translation, TranslationFeedback


@admin.register(Translation)
class TranslationAdmin(admin.ModelAdmin):
    list_display = ("source_type", "source_id", "source_language", "target_language", "provider", "created_at")
    list_filter = ("provider", "target_language")


@admin.register(TranslationFeedback)
class TranslationFeedbackAdmin(admin.ModelAdmin):
    list_display = ("translation", "user", "rating", "created_at")
    list_filter = ("rating",)
    raw_id_fields = ("translation", "user")
