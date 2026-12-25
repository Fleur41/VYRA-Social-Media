from django.conf import settings
from django.contrib.auth import get_user_model
from django.db import IntegrityError, transaction
from django.db.models import F
from django.utils import timezone
from rest_framework.exceptions import NotFound, PermissionDenied, ValidationError

from apps.antispam.checks import screen
from common.exceptions import Conflict

from .models import Community, CommunityComment, CommunityPost, Membership, ModLogEntry
from .selectors import membership_of, require_rank

User = get_user_model()
R, S, A = Membership.Role, Membership.Status, ModLogEntry.Action


def _verb():
    from apps.notifications.models import Notification

    return Notification.Verb


def _notify(**kwargs):
    from apps.notifications.services import notify

    return notify(**kwargs)


def _withdraw_join_request(community, user=None):
    """Clear the moderators' notifications about one person's request, or about everyone's."""
    from apps.notifications.services import withdraw

    withdraw(verbs=[_verb().COMMUNITY_JOIN_REQUEST], actor=user, community=community)


def _tell_moderators(community, user):
    """A join request goes to everyone who can approve it (moderator and up)."""
    approvers = Membership.objects.filter(
        community=community, status=S.ACTIVE, role__in=[R.MODERATOR, R.ADMIN, R.OWNER]
    ).select_related("user__settings")
    for m in approvers:
        _notify(recipient=m.user, actor=user, verb=_verb().COMMUNITY_JOIN_REQUEST, community=community)


MAX_PINNED = 3


def _log(community, actor, action, target_user=None, target_id=None, reason="", **details):
    ModLogEntry.objects.create(
        community=community,
        actor=actor,
        action=action,
        target_user=target_user,
        target_id=target_id,
        reason=reason,
        details=details,
    )


def _bump_members(community, delta):
    Community.objects.filter(pk=community.pk).update(member_count=F("member_count") + delta)


def _member(community, username):
    m = (
        Membership.objects.select_related("user")
        .filter(community=community, user__username__iexact=username, user__is_active=True)
        .first()
    )
    if m is None:
        raise NotFound("That person isn't in this community.")
    return m


def _outranks(actor_m, target_m):
    if actor_m.rank <= target_m.rank:
        raise PermissionDenied("You can only manage people below your role.")


# --- communities -------------------------------------------------------------


@transaction.atomic
def create_community(user, *, slug, **fields):
    if Community.objects.filter(created_by=user).count() >= settings.COMMUNITY_MAX_CREATED_PER_USER:
        raise ValidationError({"detail": "You've reached the limit of communities you can create."})
    try:
        with transaction.atomic():
            community = Community.objects.create(slug=slug.lower(), created_by=user, member_count=1, **fields)
    except IntegrityError as exc:
        raise ValidationError({"slug": ["That address is taken."]}) from exc
    Membership.objects.create(community=community, user=user, role=R.OWNER, status=S.ACTIVE)
    return community


@transaction.atomic
def update_community(actor, community, **fields):
    require_rank(actor, community, R.ADMIN)
    opening_up = (
        fields.get("visibility") == Community.Visibility.PUBLIC and community.visibility == Community.Visibility.PRIVATE
    )
    for name, value in fields.items():
        setattr(community, name, value)
    community.save()
    if opening_up:  # a public community has no waiting room: let everyone in
        pending = Membership.objects.filter(community=community, status=S.PENDING)
        _bump_members(community, pending.update(status=S.ACTIVE))
        _withdraw_join_request(community)  # nobody is left to decide about
    _log(community, actor, A.UPDATE_SETTINGS, fields=sorted(fields))
    return community


def delete_community(actor, community):
    require_rank(actor, community, R.OWNER)
    community.delete()


# --- membership --------------------------------------------------------------


@transaction.atomic
def join(user, community):
    existing = membership_of(user, community)
    if existing:
        if existing.status == S.BANNED:
            raise PermissionDenied("You can't join this community.")
        return existing
    status = S.ACTIVE if community.visibility == Community.Visibility.PUBLIC else S.PENDING
    try:
        with transaction.atomic():
            m = Membership.objects.create(community=community, user=user, status=status)
    except IntegrityError:  # a concurrent join won the race
        return membership_of(user, community)
    if status == S.ACTIVE:
        _bump_members(community, 1)
    else:
        _tell_moderators(community, user)
    return m


@transaction.atomic
def leave(user, community):
    m = membership_of(user, community)
    if m is None or m.status == S.BANNED:
        return
    if m.role == R.OWNER:
        raise Conflict("Transfer ownership or delete the community before leaving.")
    if m.status == S.ACTIVE:
        _bump_members(community, -1)
    else:
        _withdraw_join_request(community, user)  # cancelled before anyone decided
    m.delete()


@transaction.atomic
def decide_request(actor, community, username, approve):
    require_rank(actor, community, R.MODERATOR)
    m = _member(community, username)
    if m.status != S.PENDING:
        raise NotFound("There's no pending request from that person.")
    _withdraw_join_request(community, m.user)  # handled, for every moderator
    if approve:
        m.status = S.ACTIVE
        m.save(update_fields=["status", "updated_at"])
        _bump_members(community, 1)
        # From VYRA, not the moderator: who approved stays in the mod log.
        _notify(recipient=m.user, actor=None, verb=_verb().COMMUNITY_JOIN_APPROVED, community=community)
    else:
        m.delete()  # declining is silent
    _log(community, actor, A.APPROVE_MEMBER if approve else A.DECLINE_MEMBER, target_user=m.user)
    return m if approve else None


@transaction.atomic
def set_role(actor, community, username, role):
    if role == R.OWNER:
        raise ValidationError({"role": ["Use the transfer endpoint to change the owner."]})
    actor_m = require_rank(actor, community, R.ADMIN)
    target = _member(community, username)
    if target.status != S.ACTIVE:
        raise ValidationError({"detail": "Only members can be given a role."})
    _outranks(actor_m, target)
    if Membership.RANK[role] >= actor_m.rank:
        raise PermissionDenied("You can only give roles below your own.")
    previous = target.role
    target.role = role
    target.save(update_fields=["role", "updated_at"])
    _log(community, actor, A.CHANGE_ROLE, target_user=target.user, **{"from": previous, "to": role})
    return target


@transaction.atomic
def transfer_ownership(actor, community, username):
    owner_m = require_rank(actor, community, R.OWNER)
    target = _member(community, username)
    if target.status != S.ACTIVE or target.pk == owner_m.pk:
        raise ValidationError({"username": ["Choose another member of this community."]})
    owner_m.role = R.ADMIN
    owner_m.save(update_fields=["role", "updated_at"])
    target.role = R.OWNER
    target.save(update_fields=["role", "updated_at"])
    _log(community, actor, A.TRANSFER_OWNERSHIP, target_user=target.user)
    return target


@transaction.atomic
def remove_member(actor, community, username, *, ban=False, reason=""):
    actor_m = require_rank(actor, community, R.MODERATOR)
    target = _member(community, username)
    if target.status == S.BANNED:
        return target
    if target.status == S.ACTIVE:
        _outranks(actor_m, target)
        _bump_members(community, -1)
    if ban:
        target.status, target.role, target.ban_reason = S.BANNED, R.MEMBER, reason
        target.save(update_fields=["status", "role", "ban_reason", "updated_at"])
    else:
        target.delete()
    _log(community, actor, A.BAN_MEMBER if ban else A.REMOVE_MEMBER, target_user=target.user, reason=reason)
    return target


@transaction.atomic
def unban(actor, community, username):
    require_rank(actor, community, R.MODERATOR)
    target = _member(community, username)
    if target.status != S.BANNED:
        raise NotFound("That person isn't banned.")
    target.delete()
    _log(community, actor, A.UNBAN_MEMBER, target_user=target.user)


# --- posts and comments ------------------------------------------------------


def _require_participant(user, community):
    m = membership_of(user, community)
    if m is None or m.status != S.ACTIVE:
        raise PermissionDenied("Join this community to take part.")
    return m


def create_post(user, community, *, body, link_url=""):
    _require_participant(user, community)
    screen(user, f"{body}\n{link_url}", "community_post")
    return CommunityPost.objects.create(community=community, author=user, body=body, link_url=link_url)


def update_post(user, post, **fields):
    if post.author_id != user.pk:
        raise PermissionDenied("You can only edit your own posts.")
    screen(user, f"{fields.get('body', '')}\n{fields.get('link_url', '')}".strip(), "community_post")
    for name, value in fields.items():
        setattr(post, name, value)
    post.edited_at = timezone.now()
    post.save()
    return post


def delete_post(user, post):
    """Authors delete their own posts; moderators remove (see remove_post) so the action is reviewable."""
    if post.author_id != user.pk:
        raise PermissionDenied("You can only delete your own posts. Moderators can remove posts instead.")
    post.delete()


def remove_post(actor, post, reason=""):
    require_rank(actor, post.community, R.MODERATOR)
    if post.removed_at is None:
        post.removed_at, post.removed_by, post.removal_reason, post.is_pinned = timezone.now(), actor, reason, False
        post.save(update_fields=["removed_at", "removed_by", "removal_reason", "is_pinned", "updated_at"])
        _log(post.community, actor, A.REMOVE_POST, target_user=post.author, target_id=post.pk, reason=reason)
    return post


def restore_post(actor, post):
    require_rank(actor, post.community, R.MODERATOR)
    if post.removed_at is not None:
        post.removed_at, post.removed_by, post.removal_reason = None, None, ""
        post.save(update_fields=["removed_at", "removed_by", "removal_reason", "updated_at"])
        _log(post.community, actor, A.RESTORE_POST, target_user=post.author, target_id=post.pk)
    return post


def set_pinned(actor, post, pinned):
    require_rank(actor, post.community, R.MODERATOR)
    if pinned and not post.is_pinned:
        if post.community.posts.filter(is_pinned=True).count() >= MAX_PINNED:
            raise Conflict(f"A community can pin up to {MAX_PINNED} posts. Unpin one first.")
    if post.is_pinned != pinned:
        post.is_pinned = pinned
        post.save(update_fields=["is_pinned", "updated_at"])
        _log(post.community, actor, A.PIN_POST if pinned else A.UNPIN_POST, target_id=post.pk)
    return post


@transaction.atomic
def add_comment(user, post, body):
    _require_participant(user, post.community)
    screen(user, body, "community_comment")
    comment = CommunityComment.objects.create(post=post, author=user, body=body)
    CommunityPost.objects.filter(pk=post.pk).update(comment_count=F("comment_count") + 1)
    if post.author_id and post.removed_at is None:
        _notify(
            recipient=post.author,
            actor=user,
            verb=_verb().COMMUNITY_COMMENT,
            community=post.community,
            community_post=post,
        )
    return comment


@transaction.atomic
def delete_comment(user, comment):
    if comment.author_id != user.pk:
        raise PermissionDenied("You can only delete your own comments. Moderators can remove comments instead.")
    CommunityPost.objects.filter(pk=comment.post_id, comment_count__gt=0).update(comment_count=F("comment_count") - 1)
    comment.delete()


@transaction.atomic
def remove_comment(actor, comment, reason=""):
    community = comment.post.community
    require_rank(actor, community, R.MODERATOR)
    comment.removed_at, comment.removed_by, comment.removal_reason = timezone.now(), actor, reason
    comment.save(update_fields=["removed_at", "removed_by", "removal_reason", "updated_at"])
    CommunityPost.objects.filter(pk=comment.post_id, comment_count__gt=0).update(comment_count=F("comment_count") - 1)
    _log(community, actor, A.REMOVE_COMMENT, target_user=comment.author, target_id=comment.pk, reason=reason)
    return comment
