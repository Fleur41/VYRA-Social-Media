"""Recount like, comment and reply counters on other people's posts after an account is deleted."""

from django.db.models import Count, OuterRef, Subquery, Value
from django.db.models.functions import Coalesce
from django.dispatch import receiver

from apps.accounts.signals import account_deleting
from apps.posts.models import Post

from .models import Comment, CommentLike, Like


def _count(qs, field):
    return Coalesce(
        Subquery(qs.filter(**{field: OuterRef("pk")}).order_by().values(field).annotate(n=Count("pk")).values("n")[:1]),
        Value(0),
    )


@receiver(account_deleting)
def collect(sender, user, **kwargs):
    liked = set(Like.objects.filter(user=user).values_list("post_id", flat=True))
    commented = set(Comment.objects.filter(author=user).values_list("post_id", flat=True))
    parents = set(Comment.objects.filter(author=user, parent__isnull=False).values_list("parent_id", flat=True))
    liked_comments = set(CommentLike.objects.filter(user=user).values_list("comment_id", flat=True))

    def recount():
        Post.objects.filter(pk__in=liked).update(like_count=_count(Like.objects.all(), "post"))
        Post.objects.filter(pk__in=commented).update(
            comment_count=_count(Comment.objects.filter(removed_at__isnull=True), "post")
        )
        Comment.objects.filter(pk__in=parents).update(reply_count=_count(Comment.objects.all(), "parent"))
        Comment.objects.filter(pk__in=liked_comments).update(like_count=_count(CommentLike.objects.all(), "comment"))

    return recount
