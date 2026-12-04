"""
One place that knows every reportable thing: how a reporter may reach it
(the reporter must be able to see it), who is responsible for it, and what
text to snapshot as evidence.
"""

import uuid
from dataclasses import dataclass

from django.contrib.auth import get_user_model
from rest_framework.exceptions import APIException, NotFound, ValidationError

from .models import Report

User = get_user_model()
T = Report.TargetType
SNAPSHOT_LIMIT = 4000

# Report FK field that links each target type.
FIELD_FOR = {
    T.POST: "post",
    T.COMMENT: "comment",
    T.USER: "reported_user",
    T.COMMUNITY: "community",
    T.COMMUNITY_POST: "community_post",
    T.COMMUNITY_COMMENT: "community_comment",
    T.LIVE: "live_session",
    T.LIVE_COMMENT: "live_comment",
    T.OPPORTUNITY: "opportunity",
    T.AURI_MESSAGE: "auri_message",
    T.MESSAGE: "message",
    T.STORY: "story",
}


@dataclass
class Target:
    type: str
    obj: object
    responsible: object  # the account behind it (None for AURI replies)
    snapshot: str


def _uuid(value):
    try:
        return uuid.UUID(str(value))
    except ValueError:
        raise NotFound() from None


def _visible(viewer, target_type, target_id):
    """The object, if `viewer` may see it; raises NotFound otherwise."""
    from apps.auri.models import AuriMessage
    from apps.communities import selectors as communities
    from apps.interactions.models import Comment
    from apps.live import selectors as live
    from apps.live.models import LiveComment
    from apps.opportunities import selectors as opportunities
    from apps.posts.selectors import get_visible_post_or_none
    from apps.social_graph.selectors import has_blocked

    if target_type == T.USER:
        user = User.objects.filter(username__iexact=target_id, is_active=True).first()
        if user is None or has_blocked(user, viewer):  # don't reveal accounts that blocked the reporter
            raise NotFound()
        return user
    pk = _uuid(target_id)
    if target_type == T.POST:
        obj = get_visible_post_or_none(viewer, pk)
    elif target_type == T.COMMENT:
        obj = Comment.objects.filter(pk=pk, removed_at__isnull=True).first()
        if obj and not get_visible_post_or_none(viewer, obj.post_id):
            obj = None
    elif target_type == T.COMMUNITY:
        obj = communities.communities_for(viewer).filter(pk=pk).first()
    elif target_type == T.COMMUNITY_POST:
        obj = communities.get_post(viewer, pk)
    elif target_type == T.COMMUNITY_COMMENT:
        obj = communities.get_comment(viewer, pk)
    elif target_type == T.LIVE:
        obj = live.get_session(viewer, pk)
    elif target_type == T.LIVE_COMMENT:
        obj = LiveComment.objects.filter(pk=pk, removed_at__isnull=True).select_related("session").first()
        if obj:
            live.get_session(viewer, obj.session_id)
    elif target_type == T.OPPORTUNITY:
        obj = opportunities.get_opportunity(viewer, pk)
    elif target_type == T.STORY:
        from apps.stories.selectors import visible_stories_for

        obj = visible_stories_for(viewer).filter(pk=pk).first()  # live stories you can see right now
    elif target_type == T.MESSAGE:
        # A message in a chat you're in (including requests), sent by someone else. Only this
        # message goes to moderators: never the rest of the conversation.
        from apps.messaging.models import Membership, Message

        obj = (
            Message.objects.filter(pk=pk, is_unsent=False, sender__isnull=False)
            .exclude(kind=Message.Kind.SYSTEM)
            .exclude(sender=viewer)
            .filter(
                conversation__memberships__user=viewer,
                conversation__memberships__status__in=[Membership.Status.ACTIVE, Membership.Status.REQUEST],
            )
            .select_related("sender", "attachment")
            .first()
        )
    elif target_type == T.AURI_MESSAGE:
        # Only your own AURI replies, and only AURI's side of the conversation.
        obj = AuriMessage.objects.filter(pk=pk, session__user=viewer, role=AuriMessage.Role.ASSISTANT).first()
    else:
        obj = None
    if obj is None:
        raise NotFound()
    return obj


def describe(target_type, obj):
    """(responsible account, snapshot text) for a resolved object."""
    match target_type:
        case T.USER:
            return obj, f"@{obj.username} · {obj.display_name}\n{obj.bio}"
        case T.POST:
            return obj.author, obj.caption
        case T.COMMENT | T.COMMUNITY_COMMENT | T.LIVE_COMMENT:
            return obj.author, obj.body
        case T.COMMUNITY:
            owner = obj.memberships.filter(role="owner").select_related("user").first()
            return (owner.user if owner else obj.created_by), f"{obj.name}\n{obj.description}\n{obj.rules}"
        case T.COMMUNITY_POST:
            return obj.author, "\n".join(filter(None, [obj.body, obj.link_url]))
        case T.LIVE:
            return obj.host, obj.title
        case T.OPPORTUNITY:
            return obj.organizer, "\n".join(filter(None, [obj.title, obj.description, obj.compensation]))
        case T.AURI_MESSAGE:
            return None, obj.content
        case T.STORY:
            # Moderators open the story itself (kept while the report is open); the text is the evidence.
            return obj.author, "\n".join(filter(None, [f"[story {obj.media_type}]", obj.caption, obj.alt_text]))
        case T.MESSAGE:
            extra = []
            if obj.attachment_id:
                extra.append(f"[attachment: {obj.attachment.kind}]")
            if obj.shared_post_id:
                extra.append(f"[shared post {obj.shared_post_id}]")
            return obj.sender, "\n".join(filter(None, [obj.body, *extra]))
    return None, ""


def resolve(viewer, target_type, target_id):
    try:
        obj = _visible(viewer, target_type, target_id)
    except (NotFound, APIException):
        # 400 rather than 404, as since Phase 2: the report body names a target the reporter can't reach.
        raise ValidationError({"target_id": ["Target not found."]}) from None
    responsible, snapshot = describe(target_type, obj)
    return Target(target_type, obj, responsible, (snapshot or "")[:SNAPSHOT_LIMIT])


def current_object(report):
    """The live object a report points at (None once deleted)."""
    return getattr(report, FIELD_FOR[report.target_type], None) if report.target_type in FIELD_FOR else None
