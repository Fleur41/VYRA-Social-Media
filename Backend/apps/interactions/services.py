from django.db import IntegrityError, transaction
from django.db.models import F
from django.utils import timezone
from rest_framework.exceptions import PermissionDenied, ValidationError

from apps.notifications.models import Notification
from apps.notifications.services import notify, withdraw
from apps.posts.models import Post

from .models import Bookmark, Comment, Like, PostHide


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
def unlike(user, post):
    deleted, _ = Like.objects.filter(user=user, post=post).delete()
    if deleted:
        Post.objects.filter(pk=post.pk, like_count__gt=0).update(like_count=F("like_count") - 1)
        withdraw(recipient=post.author, actor=user, verbs=[Notification.Verb.LIKE], post=post)
    return bool(deleted)


@transaction.atomic
def add_comment(*, user, post, body, parent=None):
    if not post.comments_enabled:
        raise PermissionDenied("Comments are turned off for this post.")
    if parent is not None:
        if parent.post_id != post.pk:
            raise ValidationError({"parent_id": ["Reply must belong to the same post."]})
        if parent.parent_id is not None:
            parent = parent.parent  # flatten: replies attach to the top-level comment
    comment = Comment.objects.create(post=post, author=user, body=body, parent=parent)
    Post.objects.filter(pk=post.pk).update(comment_count=F("comment_count") + 1)
    if parent is not None:
        Comment.objects.filter(pk=parent.pk).update(reply_count=F("reply_count") + 1)
        notify(recipient=parent.author, actor=user, verb=Notification.Verb.REPLY, post=post, comment=comment)
    if parent is None or parent.author_id != post.author_id:
        notify(recipient=post.author, actor=user, verb=Notification.Verb.COMMENT, post=post, comment=comment)
    _sync_mentions(comment)
    return comment


def _sync_mentions(comment):
    from apps.tagging.services import sync_mentions

    sync_mentions(author=comment.author, text=comment.body, comment=comment)


@transaction.atomic
def edit_comment(comment, body):
    comment.body = body
    comment.edited_at = timezone.now()
    comment.save(update_fields=["body", "edited_at", "updated_at"])
    _sync_mentions(comment)
    return comment


@transaction.atomic
def delete_comment(comment):
    removed = 1 + (comment.replies.count() if comment.parent_id is None else 0)
    post_id, parent_id = comment.post_id, comment.parent_id
    comment.delete()
    Post.objects.filter(pk=post_id).update(comment_count=F("comment_count") - removed)
    if parent_id:
        Comment.objects.filter(pk=parent_id, reply_count__gt=0).update(reply_count=F("reply_count") - 1)


def save_post(user, post):
    Bookmark.objects.get_or_create(user=user, post=post)


def unsave_post(user, post):
    Bookmark.objects.filter(user=user, post=post).delete()


def hide_post(user, post):
    PostHide.objects.get_or_create(user=user, post=post)


def unhide_post(user, post):
    PostHide.objects.filter(user=user, post=post).delete()
