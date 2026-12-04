from django.contrib import admin

from .models import Highlight, HighlightItem


class HighlightItemInline(admin.TabularInline):
    model = HighlightItem
    raw_id_fields = ("story",)
    extra = 0


@admin.register(Highlight)
class HighlightAdmin(admin.ModelAdmin):
    list_display = ("title", "owner", "position", "created_at")
    raw_id_fields = ("owner", "cover")
    inlines = [HighlightItemInline]
