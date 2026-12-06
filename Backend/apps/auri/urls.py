from django.db import transaction
from django.urls import path

from . import views


def long_running(view):
    """AI calls can take a while: don't hold a DB transaction open for the whole request."""
    return transaction.non_atomic_requests(view)


urlpatterns = [
    path("auri/status/", views.StatusView.as_view(), name="auri-status"),
    path("auri/context/", views.ContextView.as_view(), name="auri-context"),
    path("auri/history/", views.HistoryDeleteView.as_view(), name="auri-history"),
    path("auri/sessions/", views.SessionListCreateView.as_view(), name="auri-sessions"),
    path("auri/sessions/<uuid:session_id>/", views.SessionDetailView.as_view(), name="auri-session-detail"),
    path("auri/sessions/<uuid:session_id>/clear/", views.SessionClearView.as_view(), name="auri-session-clear"),
    path(
        "auri/sessions/<uuid:session_id>/messages/",
        long_running(views.MessageListCreateView.as_view()),
        name="auri-messages",
    ),
    path(
        "auri/sessions/<uuid:session_id>/messages/stream/",
        long_running(views.MessageStreamView.as_view()),
        name="auri-messages-stream",
    ),
    path("auri/messages/<uuid:message_id>/retry/", long_running(views.MessageRetryView.as_view()), name="auri-retry"),
    path("auri/messages/<uuid:message_id>/feedback/", views.MessageFeedbackView.as_view(), name="auri-feedback"),
    path("auri/actions/", views.ActionListView.as_view(), name="auri-actions"),
    path("auri/actions/<uuid:action_id>/", views.ActionDetailView.as_view(), name="auri-action-detail"),
    path("auri/actions/<uuid:action_id>/confirm/", views.ActionConfirmView.as_view(), name="auri-action-confirm"),
    path("auri/actions/<uuid:action_id>/cancel/", views.ActionCancelView.as_view(), name="auri-action-cancel"),
    path("auri/tools/captions/", long_running(views.CaptionToolView.as_view()), name="auri-captions"),
    path("auri/tools/ideas/", long_running(views.IdeasToolView.as_view()), name="auri-ideas"),
    path("auri/tools/alt-text/", long_running(views.AltTextToolView.as_view()), name="auri-alt-text"),
    path("posts/<uuid:post_id>/why/", views.WhyThisPostView.as_view(), name="post-why"),
]
