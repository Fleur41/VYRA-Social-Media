from django.urls import path

from . import views

urlpatterns = [
    path("conversations/", views.ConversationListView.as_view(), name="conversations"),
    path("conversations/direct/", views.DirectStartView.as_view(), name="conversation-direct"),
    path("conversations/group/", views.GroupCreateView.as_view(), name="conversation-group"),
    path("conversations/<uuid:conversation_id>/", views.ConversationDetailView.as_view(), name="conversation-detail"),
    path(
        "conversations/<uuid:conversation_id>/messages/",
        views.MessageListCreateView.as_view(),
        name="conversation-messages",
    ),
    path("conversations/<uuid:conversation_id>/read/", views.ReadView.as_view(), name="conversation-read"),
    path("conversations/<uuid:conversation_id>/accept/", views.AcceptRequestView.as_view(), name="conversation-accept"),
    path(
        "conversations/<uuid:conversation_id>/decline/", views.DeclineRequestView.as_view(), name="conversation-decline"
    ),
    path("conversations/<uuid:conversation_id>/leave/", views.LeaveView.as_view(), name="conversation-leave"),
    path("conversations/<uuid:conversation_id>/clear/", views.ClearView.as_view(), name="conversation-clear"),
    path("conversations/<uuid:conversation_id>/mute/", views.MuteView.as_view(), name="conversation-mute"),
    path("conversations/<uuid:conversation_id>/members/", views.MembersView.as_view(), name="conversation-members"),
    path(
        "conversations/<uuid:conversation_id>/members/<str:username>/",
        views.MemberRemoveView.as_view(),
        name="conversation-member-remove",
    ),
    path("messages/attachments/", views.AttachmentUploadView.as_view(), name="message-attachment-upload"),
    path(
        "messages/attachments/<uuid:attachment_id>/", views.AttachmentFileView.as_view(), name="message-attachment-file"
    ),
    path("messages/<uuid:message_id>/react/", views.MessageReactView.as_view(), name="message-react"),
    path("messages/<uuid:message_id>/unsend/", views.MessageUnsendView.as_view(), name="message-unsend"),
    path("messages/<uuid:message_id>/hide/", views.MessageHideView.as_view(), name="message-hide"),
]
