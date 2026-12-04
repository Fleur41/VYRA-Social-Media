from datetime import timedelta

from django.conf import settings
from django.db import transaction
from django.db.models import F
from django.utils import timezone

from apps.posts.models import Post

from .models import PostShare, PostView, Source

MAX_BATCH = 50


@transaction.atomic
def record_views(viewer, post_ids, source=Source.OTHER):
    """
    The app reports posts that were on screen (at least half visible for a second; a reel
    once it has played for a second). Only posts the viewer may see count, never their own,
    and each person counts once per post. Returns how many new views were counted.
    """
    from apps.posts.selectors import visible_posts_for

    ids = list(dict.fromkeys(post_ids))[:MAX_BATCH]
    visible = set(visible_posts_for(viewer).filter(pk__in=ids).exclude(author=viewer).values_list("pk", flat=True))
    if not visible:
        return 0
    now = timezone.now()
    seen = set(PostView.objects.filter(viewer=viewer, post_id__in=visible).values_list("post_id", flat=True))
    if seen:
        PostView.objects.filter(viewer=viewer, post_id__in=seen).update(last_viewed_at=now)
    new = visible - seen
    if new:
        PostView.objects.bulk_create(
            [PostView(post_id=pk, viewer=viewer, source=source, last_viewed_at=now) for pk in new],
            ignore_conflicts=True,  # a parallel batch already counted it; at worst one extra view
        )
        Post.objects.filter(pk__in=new).update(view_count=F("view_count") + 1)
    return len(new)


@transaction.atomic
def record_share(user, post, channel):
    """Count a share once per person, post and channel. The author's own shares don't count."""
    if post.author_id == user.pk:
        return False
    _, created = PostShare.objects.get_or_create(post=post, user=user, channel=channel)
    if created:
        Post.objects.filter(pk=post.pk).update(share_count=F("share_count") + 1)
    return created


def share_url(post):
    return settings.POST_SHARE_URL.format(id=post.pk)


def purge_old_views():
    cutoff = timezone.now() - timedelta(days=settings.VIEW_RETENTION_DAYS)
    deleted, _ = PostView.objects.filter(last_viewed_at__lt=cutoff).delete()
    return deleted


def seen_ids(viewer, post_ids):
    """Of these posts, the ones the viewer saw in the last SEEN_DEMOTION_DAYS (feeds sink them)."""
    since = timezone.now() - timedelta(days=settings.SEEN_DEMOTION_DAYS)
    return set(
        PostView.objects.filter(viewer=viewer, post_id__in=list(post_ids), last_viewed_at__gte=since).values_list(
            "post_id", flat=True
        )
    )
