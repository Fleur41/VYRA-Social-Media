from datetime import UTC, datetime

from django.db.models import Count, OuterRef, Subquery, Value
from django.db.models.functions import Coalesce, Greatest
from rest_framework.exceptions import NotFound

from .models import Conversation, Membership, Message

OPEN_STATUSES = (Membership.Status.ACTIVE, Membership.Status.REQUEST)
_EPOCH = datetime(1970, 1, 1, tzinfo=UTC)


def get_membership(user, conversation_id, statuses=OPEN_STATUSES):
    """The requester's membership, or 404 — non-members never learn a chat exists."""
    membership = (
        Membership.objects.select_related("conversation")
        .filter(conversation_id=conversation_id, user=user, status__in=statuses)
        .first()
    )
    if membership is None:
        raise NotFound("Conversation not found.")
    return membership


def conversations_for(user, box="inbox"):
    """Inbox = chats I'm active in; requests = DMs/groups waiting for me to accept."""
    status = Membership.Status.REQUEST if box == "requests" else Membership.Status.ACTIVE
    mine = Membership.objects.filter(conversation=OuterRef("pk"), user=user)
    joined = Subquery(mine.values("created_at")[:1])
    # Unread = messages from others after the later of "last read" and "cleared chat".
    since = Greatest(
        Coalesce(Subquery(mine.values("last_read_at")[:1]), joined),
        Coalesce(Subquery(mine.values("cleared_at")[:1]), joined),
    )
    unread = (
        Message.objects.filter(conversation=OuterRef("pk"), created_at__gt=OuterRef("my_since"), is_unsent=False)
        .exclude(sender=user)
        .order_by()
        .values("conversation")
        .annotate(c=Count("pk"))
        .values("c")[:1]
    )
    # The newest message this user can still see (same rules as visible_messages), so a
    # page of chats loads its previews in one query instead of one per chat.
    last_visible = (
        Message.objects.filter(conversation=OuterRef("pk"), created_at__gt=OuterRef("my_cleared"))
        .exclude(hidden_for__user_id=user.pk)
        .order_by("-created_at")
        .values("pk")[:1]
    )
    return (
        Conversation.objects.filter(memberships__user=user, memberships__status=status)
        .annotate(my_since=since, my_muted=Subquery(mine.values("is_muted")[:1]))
        .annotate(my_cleared=Coalesce(Subquery(mine.values("cleared_at")[:1]), Value(_EPOCH)))
        .annotate(unread_count=Coalesce(Subquery(unread), Value(0)), last_message_id=Subquery(last_visible))
        # A direct chat appears once it has a message; empty groups show immediately.
        .exclude(kind=Conversation.Kind.DIRECT, last_message_at__isnull=True)
        .prefetch_related("memberships__user__settings")
    )


def _with_preview_relations(qs):
    return qs.select_related(
        "sender", "attachment", "reply_to__sender", "shared_post__author", "story__author"
    ).prefetch_related("reactions", "shared_post__media")


def messages_by_id(ids):
    """{id: message} with everything MessageSerializer needs, in a fixed number of queries."""
    ids = [i for i in ids if i]
    return {m.pk: m for m in _with_preview_relations(Message.objects.filter(pk__in=ids))} if ids else {}


def visible_messages(membership):
    qs = _with_preview_relations(
        Message.objects.filter(conversation_id=membership.conversation_id).exclude(
            hidden_for__user_id=membership.user_id
        )
    )
    if membership.cleared_at:
        qs = qs.filter(created_at__gt=membership.cleared_at)
    return qs


def last_message(conversation, membership):
    return visible_messages(membership).filter(conversation=conversation).order_by("-created_at").first()


def active_member_ids(conversation, include_requests=True):
    statuses = OPEN_STATUSES if include_requests else (Membership.Status.ACTIVE,)
    return list(
        Membership.objects.filter(conversation=conversation, status__in=statuses).values_list("user_id", flat=True)
    )


def other_direct_member(conversation, user):
    return (
        Membership.objects.filter(conversation=conversation)
        .exclude(user=user)
        .select_related("user", "user__settings")
        .first()
    )
