from django.contrib import admin

from .models import Mention, PostTag


@admin.register(PostTag)
class PostTagAdmin(admin.ModelAdmin):
    list_display = ("post", "user", "tagged_by", "status", "created_at")
    list_filter = ("status",)
    raw_id_fields = ("post", "user", "tagged_by", "media")


@admin.register(Mention)
class MentionAdmin(admin.ModelAdmin):
    list_display = ("user", "author", "post", "comment", "created_at")
    raw_id_fields = ("user", "author", "post", "comment")
