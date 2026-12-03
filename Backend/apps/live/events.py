"""Live events go to the host and everyone currently watching (see ADR-023 for scaling notes)."""

from apps.realtime.events import send_to_users

from .selectors import current_viewer_ids


def audience(session):
    return [session.host_id, *current_viewer_ids(session)]


def session_updated(session, recipients=None):
    """`recipients` lets callers capture the audience before viewers are marked as left."""
    from .serializers import LiveSessionSerializer

    send_to_users(recipients or audience(session), "live.updated", LiveSessionSerializer(session).data)


def comment_posted(comment):
    from .serializers import LiveCommentSerializer

    send_to_users(audience(comment.session), "live.comment", LiveCommentSerializer(comment).data)


def comment_removed(comment):
    data = {"session_id": str(comment.session_id), "comment_id": str(comment.pk)}
    send_to_users(audience(comment.session), "live.comment_removed", data)


def viewer_removed(session, user_id):
    send_to_users([user_id], "live.removed", {"session_id": str(session.pk)})
