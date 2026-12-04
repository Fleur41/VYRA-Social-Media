"""Write-side operations on the social graph."""

from django.db import IntegrityError, transaction
from django.db.models import Q
from rest_framework.exceptions import NotFound, PermissionDenied, ValidationError

from apps.notifications.models import Notification
from apps.notifications.services import notify, withdraw

from .models import Block, CloseFriend, Follow, Mute, Restrict, StoryHide
from .selectors import is_blocked_between


def _ensure_not_self(user, target, action):
    if user.pk == target.pk:
        raise ValidationError({"detail": f"You cannot {action} yourself."})


@transaction.atomic
def follow(user, target):
    """Follow `target`, or send a request if the account is private. Idempotent."""
    _ensure_not_self(user, target, "follow")
    if is_blocked_between(user, target):
        # Don't reveal who blocked whom.
        raise NotFound("User not found.")
    existing = Follow.objects.filter(follower=user, following=target).first()
    if existing:
        return existing
    status = Follow.Status.PENDING if target.is_private else Follow.Status.ACCEPTED
    try:
        with transaction.atomic():
            edge = Follow.objects.create(follower=user, following=target, status=status)
    except IntegrityError:  # concurrent duplicate request
        return Follow.objects.get(follower=user, following=target)
    verb = Notification.Verb.FOLLOW_REQUEST if status == Follow.Status.PENDING else Notification.Verb.FOLLOW
    notify(recipient=target, actor=user, verb=verb)
    return edge


@transaction.atomic
def unfollow(user, target):
    """Unfollow, or cancel a pending request. Idempotent."""
    deleted, _ = Follow.objects.filter(follower=user, following=target).delete()
    if deleted:
        withdraw(recipient=target, actor=user, verbs=[Notification.Verb.FOLLOW, Notification.Verb.FOLLOW_REQUEST])


def _get_pending(owner, requester):
    edge = Follow.objects.filter(follower=requester, following=owner, status=Follow.Status.PENDING).first()
    if not edge:
        raise NotFound("Follow request not found.")
    return edge


@transaction.atomic
def accept_request(owner, requester):
    edge = _get_pending(owner, requester)
    edge.status = Follow.Status.ACCEPTED
    edge.save(update_fields=["status", "updated_at"])
    withdraw(recipient=owner, actor=requester, verbs=[Notification.Verb.FOLLOW_REQUEST])
    notify(recipient=requester, actor=owner, verb=Notification.Verb.FOLLOW_ACCEPTED)
    return edge


@transaction.atomic
def reject_request(owner, requester):
    edge = _get_pending(owner, requester)
    edge.delete()
    withdraw(recipient=owner, actor=requester, verbs=[Notification.Verb.FOLLOW_REQUEST])


@transaction.atomic
def approve_all_pending_requests(owner):
    pending = Follow.objects.filter(following=owner, status=Follow.Status.PENDING)
    requester_ids = list(pending.values_list("follower_id", flat=True))
    pending.update(status=Follow.Status.ACCEPTED)
    Notification.objects.filter(
        recipient=owner, actor_id__in=requester_ids, verb=Notification.Verb.FOLLOW_REQUEST
    ).update(verb=Notification.Verb.FOLLOW)


@transaction.atomic
def remove_follower(owner, follower):
    Follow.objects.filter(follower=follower, following=owner).delete()


@transaction.atomic
def block(user, target):
    """Block removes follow edges and close-friend links in both directions."""
    _ensure_not_self(user, target, "block")
    Follow.objects.filter(Q(follower=user, following=target) | Q(follower=target, following=user)).delete()
    CloseFriend.objects.filter(Q(owner=user, friend=target) | Q(owner=target, friend=user)).delete()
    Notification.objects.filter(Q(recipient=user, actor=target) | Q(recipient=target, actor=user)).delete()
    obj, _ = Block.objects.get_or_create(blocker=user, blocked=target)
    return obj


def unblock(user, target):
    Block.objects.filter(blocker=user, blocked=target).delete()


def mute(user, target):
    _ensure_not_self(user, target, "mute")
    obj, _ = Mute.objects.get_or_create(muter=user, muted=target)
    return obj


def unmute(user, target):
    Mute.objects.filter(muter=user, muted=target).delete()


def restrict(user, target):
    """Also moves your existing chat with them into your message requests."""
    from apps.messaging.models import Conversation, Membership

    _ensure_not_self(user, target, "restrict")
    obj, _ = Restrict.objects.get_or_create(restrictor=user, restricted=target)
    key = ":".join(sorted([str(user.pk), str(target.pk)]))
    Membership.objects.filter(
        conversation__kind=Conversation.Kind.DIRECT,
        conversation__direct_key=key,
        user=user,
        status=Membership.Status.ACTIVE,
    ).update(status=Membership.Status.REQUEST)
    return obj


def unrestrict(user, target):
    Restrict.objects.filter(restrictor=user, restricted=target).delete()


def hide_story_from(owner, target):
    _ensure_not_self(owner, target, "hide your story from")
    obj, _ = StoryHide.objects.get_or_create(owner=owner, hidden=target)
    return obj


def unhide_story_from(owner, target):
    StoryHide.objects.filter(owner=owner, hidden=target).delete()


def add_close_friend(owner, friend):
    _ensure_not_self(owner, friend, "add")
    if is_blocked_between(owner, friend):
        raise PermissionDenied("You can't add this person.")
    obj, _ = CloseFriend.objects.get_or_create(owner=owner, friend=friend)
    return obj


def remove_close_friend(owner, friend):
    CloseFriend.objects.filter(owner=owner, friend=friend).delete()
