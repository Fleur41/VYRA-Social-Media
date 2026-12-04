from django.conf import settings
from django.db.models import Count

from apps.social_graph.models import Follow

from .models import PostShare, PostView


def post_insights(post):
    """Numbers for the post's author. Breakdown of views covers the retention window only."""
    from apps.interactions.models import Bookmark

    views = PostView.objects.filter(post=post)
    followers = Follow.objects.filter(following_id=post.author_id, status=Follow.Status.ACCEPTED).values("follower_id")
    return {
        "view_count": post.view_count,
        "like_count": post.like_count,
        "comment_count": post.comment_count,
        "repost_count": post.repost_count,
        "save_count": Bookmark.objects.filter(post=post).count(),
        "share_count": post.share_count,
        "shares_by_channel": dict(
            PostShare.objects.filter(post=post).values("channel").annotate(n=Count("id")).values_list("channel", "n")
        ),
        "recent_views_by_source": dict(views.values("source").annotate(n=Count("id")).values_list("source", "n")),
        "recent_views_from_followers": views.filter(viewer_id__in=followers).count(),
        "recent_window_days": settings.VIEW_RETENTION_DAYS,
    }
