"""What a page of notifications shows beside each row: the post's picture, and a Follow back button's state."""

from apps.posts.models import PostMedia
from apps.posts.selectors import visible_posts_for
from apps.social_graph.models import Follow

from .models import Notification

# Notifications about someone following you, which get a Follow back button.
FOLLOW_VERBS = {Notification.Verb.FOLLOW, Notification.Verb.FOLLOW_ACCEPTED}


def post_thumbnails(viewer, post_ids):
    """{post id: the file to show} for the posts `viewer` can still see. A repost shows what it reposts."""
    if not post_ids:
        return {}
    shown = dict(visible_posts_for(viewer).filter(pk__in=post_ids).values_list("pk", "repost_of_id"))
    source = {pk: original or pk for pk, original in shown.items()}
    first = {}
    for media in PostMedia.objects.filter(post_id__in=set(source.values())).order_by("position", "created_at"):
        if media.post_id in first:
            continue
        if media.thumbnail:
            first[media.post_id] = media.thumbnail
        elif media.media_type == PostMedia.MediaType.IMAGE:
            first[media.post_id] = media.file
    return {pk: first[original] for pk, original in source.items() if original in first}


def follow_states(viewer, user_ids):
    """{user id: 'following' | 'pending'}; anyone missing isn't followed."""
    if not user_ids:
        return {}
    edges = Follow.objects.filter(follower=viewer, following_id__in=user_ids).values_list("following_id", "status")
    return {user_id: "following" if edge == Follow.Status.ACCEPTED else "pending" for user_id, edge in edges}
