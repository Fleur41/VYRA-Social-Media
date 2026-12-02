from django.contrib import admin

from .models import Hashtag, Post, PostMedia


class PostMediaInline(admin.TabularInline):
    model = PostMedia
    extra = 0
    raw_id_fields = ("owner",)


@admin.register(Post)
class PostAdmin(admin.ModelAdmin):
    list_display = ("id", "author", "visibility", "is_archived", "like_count", "comment_count", "created_at")
    list_filter = ("visibility", "is_archived")
    search_fields = ("caption", "author__username")
    raw_id_fields = ("author", "repost_of")
    inlines = [PostMediaInline]


@admin.register(Hashtag)
class HashtagAdmin(admin.ModelAdmin):
    search_fields = ("name",)
