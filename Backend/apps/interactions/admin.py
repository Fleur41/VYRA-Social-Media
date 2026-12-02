from django.contrib import admin

from .models import Bookmark, Comment, Like, PostHide


@admin.register(Comment)
class CommentAdmin(admin.ModelAdmin):
    list_display = ("id", "author", "post", "parent", "created_at")
    search_fields = ("body", "author__username")
    raw_id_fields = ("author", "post", "parent")


for model in (Like, Bookmark, PostHide):
    admin.site.register(model)
