"""
Read-side privacy rules. Every endpoint that exposes another user's content
must go through these helpers so authorization is enforced server-side.
"""

from django.db.models import Q

from .models import Block, CloseFriend, Follow, Mute, Restrict


def is_blocked_between(user_a, user_b):
    if not user_a or not user_b or not user_a.is_authenticated:
        return False
    return Block.objects.filter(Q(blocker=user_a, blocked=user_b) | Q(blocker=user_b, blocked=user_a)).exists()


def has_blocked(blocker, blocked):
    return Block.objects.filter(blocker=blocker, blocked=blocked).exists()


def is_following(follower, following):
    if not follower or not follower.is_authenticated:
        return False
    return Follow.objects.filter(follower=follower, following=following, status=Follow.Status.ACCEPTED).exists()


# What follow_status() answers, as API choices.
FOLLOW_STATES = ["none", "pending", "following"]


def follow_status(follower, following):
    """'none' | 'pending' | 'following'"""
    if not follower or not follower.is_authenticated or follower == following:
        return "none"
    edge = Follow.objects.filter(follower=follower, following=following).values_list("status", flat=True).first()
    if edge == Follow.Status.ACCEPTED:
        return "following"
    if edge == Follow.Status.PENDING:
        return "pending"
    return "none"


def follow_statuses(follower, user_ids):
    """follow_status for many people at once: {user id: 'none' | 'pending' | 'following'}."""
    statuses = {user_id: "none" for user_id in user_ids}
    if not follower or not follower.is_authenticated or not statuses:
        return statuses
    edges = Follow.objects.filter(follower=follower, following_id__in=statuses).values_list("following_id", "status")
    for user_id, status in edges:
        statuses[user_id] = "following" if status == Follow.Status.ACCEPTED else "pending"
    return statuses


def is_close_friend(owner, viewer):
    return CloseFriend.objects.filter(owner=owner, friend=viewer).exists()


def is_muted(muter, muted):
    return Mute.objects.filter(muter=muter, muted=muted).exists()


def can_view_profile_content(viewer, owner):
    """May `viewer` see `owner`'s posts, followers and following lists?"""
    if viewer and viewer.is_authenticated and viewer.pk == owner.pk:
        return True
    if is_blocked_between(viewer, owner):
        return False
    if not owner.is_private:
        return True
    return is_following(viewer, owner)


def blocked_user_ids(user):
    """IDs of everyone `user` has blocked or been blocked by."""
    if not user or not user.is_authenticated:
        return set()
    made = Block.objects.filter(blocker=user).values_list("blocked_id", flat=True)
    received = Block.objects.filter(blocked=user).values_list("blocker_id", flat=True)
    return set(made) | set(received)


def following_ids(user):
    return Follow.objects.filter(follower=user, status=Follow.Status.ACCEPTED).values_list("following_id", flat=True)


def muted_ids(user):
    return Mute.objects.filter(muter=user).values_list("muted_id", flat=True)


def close_friend_of_ids(user):
    """Owners who list `user` as a close friend."""
    return CloseFriend.objects.filter(friend=user).values_list("owner_id", flat=True)


def has_restricted(restrictor, restricted):
    if not restrictor or not restricted or not getattr(restricted, "is_authenticated", True):
        return False
    return Restrict.objects.filter(restrictor=restrictor, restricted=restricted).exists()


def restricted_ids(user):
    return Restrict.objects.filter(restrictor=user).values_list("restricted_id", flat=True)


def story_hidden_from_ids(viewer):
    """Owners who hid their stories from `viewer`."""
    from .models import StoryHide

    return StoryHide.objects.filter(hidden=viewer).values_list("owner_id", flat=True)


def hides_story_from(owner, viewer):
    from .models import StoryHide

    return StoryHide.objects.filter(owner=owner, hidden=viewer).exists()
