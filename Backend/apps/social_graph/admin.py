from django.contrib import admin

from .models import Block, CloseFriend, Follow, Mute


@admin.register(Follow)
class FollowAdmin(admin.ModelAdmin):
    list_display = ("follower", "following", "status", "created_at")
    list_filter = ("status",)
    raw_id_fields = ("follower", "following")


for model in (Block, Mute, CloseFriend):
    admin.site.register(model)
