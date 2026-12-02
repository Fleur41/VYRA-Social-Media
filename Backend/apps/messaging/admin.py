from django.contrib import admin

from .models import Attachment, Conversation, Membership, Message

# Admin shows metadata only; message bodies are private and not listed.


class MembershipInline(admin.TabularInline):
    model = Membership
    extra = 0
    raw_id_fields = ("user",)


@admin.register(Conversation)
class ConversationAdmin(admin.ModelAdmin):
    list_display = ("id", "kind", "title", "last_message_at", "created_at")
    list_filter = ("kind",)
    inlines = [MembershipInline]


@admin.register(Message)
class MessageAdmin(admin.ModelAdmin):
    list_display = ("id", "conversation", "sender", "kind", "is_unsent", "created_at")
    list_filter = ("kind", "is_unsent")
    raw_id_fields = ("conversation", "sender", "attachment", "shared_post", "reply_to")
    exclude = ("body",)


@admin.register(Attachment)
class AttachmentAdmin(admin.ModelAdmin):
    list_display = ("id", "uploader", "kind", "content_type", "size", "created_at")
    raw_id_fields = ("uploader",)
