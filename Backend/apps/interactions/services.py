from django.db import IntegrityError, transaction
from django.db.models import F
from django.utils import timezone
from rest_framework.exceptions import PermissionDenied, ValidationError

from apps.notifications.models import Notification
from apps.notifications.services import notify, withdraw
from apps.posts.models import Post

from .models import Bookmark, Comment, CommentLike, Like, PostHide


@transaction.atomic
def like(user, post):
    """Idempotent: liking twice is a no-op (safe for client retries)."""
    try:
        with transaction.atomic():
            Like.objects.create(user=user, post=post)
    except IntegrityError:
        return False
    Post.objects.filter(pk=post.pk).update(like_count=F("like_count") + 1)
    notify(recipient=post.author, actor=user, verb=Notification.Verb.LIKE, post=post)
    return True


@transaction.atomic
def like_comment(user, comment):
    """Idempotent, like [like]. The comment's author hears about it, under the same setting as post likes."""
    try:
        with transaction.atomic():
            CommentLike.objects.create(user=user, comment=comment)
    except IntegrityError:
        return False
    Comment.objects.filter(pk=comment.pk).update(like_count=F("like_count") + 1)
    notify(
        recipient=comment.author, actor=user, verb=Notification.Verb.COMMENT_LIKE, post=comment.post, comment=comment
    )
    return True


@transaction.atomic
def unlike_comment(user, comment):
    deleted, _ = CommentLike.objects.filter(user=user, comment=comment).delete()
    if deleted:
        Comment.objects.filter(pk=comment.pk, like_count__gt=0).update(like_count=F("like_count") - 1)
        withdraw(recipient=comment.author, actor=user, verbs=[Notification.Verb.COMMENT_LIKE], comment=comment)
    return bool(deleted)


@transaction.atomic
def unlike(user, post):
    deleted, _ = Like.objects.filter(user=user, post=post).delete()
    if deleted:
        Post.objects.filter(pk=post.pk, like_count__gt=0).update(like_count=F("like_count") - 1)
        withdraw(recipient=post.author, actor=user, verbs=[Notification.Verb.LIKE], post=post)
    return bool(deleted)


@transaction.atomic
def add_comment(*, user, post, body, parent=None):
    from apps.antispam.checks import screen

    screen(user, body, "comment")
    if not post.comments_enabled:
        raise PermissionDenied("Comments are turned off for this post.")
    if parent is not None:
        if parent.post_id != post.pk:
            raise ValidationError({"parent_id": ["Reply must belong to the same post."]})
        if parent.parent_id is not None:
            parent = parent.parent  # flatten: replies attach to the top-level comment
    from apps.social_graph.selectors import has_restricted

    restricted = has_restricted(post.author, user)
    comment = Comment.objects.create(post=post, author=user, body=body, parent=parent, restricted=restricted)
    if restricted:
        # Visible only to the commenter and the post's author: no counts, notifications or mentions.
        return comment
    _publish(comment)
    return comment


def _publish(comment):
    """Count a visible comment and tell the people involved."""
    post, parent, user = comment.post, comment.parent, comment.author
    Post.objects.filter(pk=post.pk).update(comment_count=F("comment_count") + 1)
    if parent is not None:
        Comment.objects.filter(pk=parent.pk).update(reply_count=F("reply_count") + 1)
        notify(recipient=parent.author, actor=user, verb=Notification.Verb.REPLY, post=post, comment=comment)
    if parent is None or parent.author_id != post.author_id:
        notify(recipient=post.author, actor=user, verb=Notification.Verb.COMMENT, post=post, comment=comment)
    _sync_mentions(comment)


@transaction.atomic
def approve_comment(comment):
    """The post's author shows a restricted person's comment to everyone."""
    if not comment.restricted:
        raise ValidationError({"detail": "This comment is already visible."})
    comment.restricted = False
    comment.save(update_fields=["restricted", "updated_at"])
    _publish(comment)
    return comment


def _sync_mentions(comment):
    from apps.tagging.services import sync_mentions

    sync_mentions(author=comment.author, text=comment.body, comment=comment)


@transaction.atomic
def edit_comment(comment, body):
    from apps.antispam.checks import screen

    screen(comment.author, body, "comment")
    comment.body = body
    comment.edited_at = timezone.now()
    comment.save(update_fields=["body", "edited_at", "updated_at"])
    if not comment.restricted:
        _sync_mentions(comment)
    return comment


@transaction.atomic
def delete_comment(comment):
    # Only visible (counted) comments come off the counters.
    counted = 0 if comment.restricted else 1
    if comment.parent_id is None:
        counted += comment.replies.filter(restricted=False).count()
    post_id, parent_id = comment.post_id, comment.parent_id
    comment.delete()
    if counted:
        Post.objects.filter(pk=post_id, comment_count__gte=counted).update(comment_count=F("comment_count") - counted)
    if parent_id and counted:
        Comment.objects.filter(pk=parent_id, reply_count__gt=0).update(reply_count=F("reply_count") - 1)


def save_post(user, post):
    Bookmark.objects.get_or_create(user=user, post=post)


def unsave_post(user, post):
    Bookmark.objects.filter(user=user, post=post).delete()


def hide_post(user, post):
    PostHide.objects.get_or_create(user=user, post=post)


def unhide_post(user, post):
    PostHide.objects.filter(user=user, post=post).delete()
