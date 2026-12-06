"""
The confirmation gate. AURI only ever creates PROPOSED actions; this module turns a
proposal into a real change, and only when the owner confirms it. It goes through the
same services and permission checks as tapping the button yourself.
"""

from django.contrib.auth import get_user_model
from django.db import transaction
from django.utils import timezone
from rest_framework.exceptions import APIException, NotFound, ValidationError

from common.exceptions import Conflict

from .models import AuriAction

User = get_user_model()
A = AuriAction.Status


def get_action(user, action_id, lock=False):
    qs = AuriAction.objects.filter(pk=action_id, user=user)
    if lock:
        qs = qs.select_for_update()
    action = qs.first()
    if action is None:
        raise NotFound("Action not found.")
    _expire_if_due(action)
    return action


def _expire_if_due(action):
    if action.status == A.PROPOSED and action.expires_at <= timezone.now():
        action.status = A.EXPIRED
        action.save(update_fields=["status", "updated_at"])


def _target(username):
    target = User.objects.filter(username__iexact=username, is_active=True).first()
    if target is None:
        raise NotFound("User not found.")
    return target


def _create_post(user, p):
    from apps.posts.services import create_post

    post = create_post(author=user, caption=p["caption"], visibility=p["visibility"])
    return {"post_id": str(post.pk)}


def _send_message(user, p):
    from apps.messaging.selectors import get_membership
    from apps.messaging.services import send_message, start_direct

    conversation = start_direct(user, _target(p["username"]))
    message, _ = send_message(membership=get_membership(user, conversation.pk), body=p["body"])
    return {"conversation_id": str(conversation.pk), "message_id": str(message.pk)}


def _follow(user, p):
    from apps.social_graph.services import follow

    edge = follow(user, _target(p["username"]))
    return {"username": p["username"], "follow_status": "pending" if edge.status == "pending" else "following"}


def _join_mission(user, p):
    from apps.missions.services import get_template, join

    enrollment = join(user, get_template(p["slug"]))
    return {"enrollment_id": str(enrollment.pk)}


def _join_community(user, p):
    from apps.communities.selectors import get_community
    from apps.communities.services import join

    membership = join(user, get_community(user, p["slug"]))
    return {"slug": p["slug"], "status": membership.status}


def _respond_opportunity(user, p):
    from apps.opportunities.selectors import get_opportunity
    from apps.opportunities.services import respond

    response = respond(user, get_opportunity(user, p["opportunity_id"]), p.get("message", ""))
    return {"opportunity_id": p["opportunity_id"], "response_id": str(response.pk)}


def _share_post(user, p):
    from apps.messaging.selectors import get_membership
    from apps.messaging.services import send_message, start_direct

    conversation = start_direct(user, _target(p["username"]))
    message, _ = send_message(
        membership=get_membership(user, conversation.pk), body=p.get("body", ""), shared_post_id=p["post_id"]
    )
    return {"conversation_id": str(conversation.pk), "message_id": str(message.pk)}


EXECUTE = {
    AuriAction.Kind.CREATE_POST: _create_post,
    AuriAction.Kind.SEND_MESSAGE: _send_message,
    AuriAction.Kind.FOLLOW_USER: _follow,
    AuriAction.Kind.JOIN_MISSION: _join_mission,
    AuriAction.Kind.JOIN_COMMUNITY: _join_community,
    AuriAction.Kind.RESPOND_OPPORTUNITY: _respond_opportunity,
    AuriAction.Kind.SHARE_POST: _share_post,
}

EDITABLE = {
    AuriAction.Kind.CREATE_POST: {"caption": 2200, "visibility": None},
    AuriAction.Kind.SEND_MESSAGE: {"body": 1000},
    AuriAction.Kind.RESPOND_OPPORTUNITY: {"message": 1000},
    AuriAction.Kind.SHARE_POST: {"body": 1000},
}
# Optional text: a response note or a message alongside a shared post may be left empty.
MAY_BE_EMPTY = {(AuriAction.Kind.RESPOND_OPPORTUNITY, "message"), (AuriAction.Kind.SHARE_POST, "body")}


@transaction.atomic
def edit(user, action_id, changes):
    """Let the user adjust a draft (caption, message text) before confirming."""
    action = get_action(user, action_id, lock=True)
    if action.status != A.PROPOSED:
        raise Conflict(f"This draft is {action.status}.")
    allowed = EDITABLE.get(action.kind, {})
    unknown = set(changes) - set(allowed)
    if unknown or not changes:
        raise ValidationError({"detail": f"Editable fields: {sorted(allowed) or 'none'}."})
    for key, value in changes.items():
        if not isinstance(value, str) or (not value.strip() and (action.kind, key) not in MAY_BE_EMPTY):
            raise ValidationError({key: ["Can't be empty."]})
        if key == "visibility" and value not in ("public", "followers", "close_friends"):
            raise ValidationError({key: ["Invalid visibility."]})
        if allowed[key] and len(value) > allowed[key]:
            raise ValidationError({key: [f"At most {allowed[key]} characters."]})
        action.payload[key] = value.strip()
    action.save(update_fields=["payload", "updated_at"])
    return action


def confirm(user, action_id):
    """
    Returns (action, error_status). On failure the action is marked failed and the
    real API error is passed back. Nothing is reported as done unless it was.
    """
    with transaction.atomic():
        action = get_action(user, action_id, lock=True)
        if action.status != A.PROPOSED:
            raise Conflict(f"This draft is {action.status}.")
        try:
            with transaction.atomic():
                result = EXECUTE[action.kind](user, action.payload)
        except APIException as exc:
            action.status, action.error = A.FAILED, str(exc.detail)[:255]
            action.decided_at = timezone.now()
            action.save(update_fields=["status", "error", "decided_at", "updated_at"])
            return action, exc.status_code
        action.status, action.result, action.decided_at = A.CONFIRMED, result, timezone.now()
        action.save(update_fields=["status", "result", "decided_at", "updated_at"])
        return action, None


@transaction.atomic
def cancel(user, action_id):
    action = get_action(user, action_id, lock=True)
    if action.status != A.PROPOSED:
        raise Conflict(f"This draft is {action.status}.")
    action.status, action.decided_at = A.CANCELLED, timezone.now()
    action.save(update_fields=["status", "decided_at", "updated_at"])
    return action


def expire_stale():
    return AuriAction.objects.filter(status=A.PROPOSED, expires_at__lte=timezone.now()).update(
        status=A.EXPIRED, updated_at=timezone.now()
    )
