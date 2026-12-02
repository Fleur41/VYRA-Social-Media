from apps.posts.models import Post
from apps.posts.selectors import visible_posts_for
from apps.social_graph.selectors import muted_ids


def reels_feed_for(viewer):
    """
    Reels the viewer may see, newest first, excluding muted accounts and hidden
    reels. Relevance/diversity ranking arrives with the recommendations phase.
    """
    return (
        visible_posts_for(viewer)
        .filter(kind=Post.Kind.REEL)
        .exclude(author_id__in=muted_ids(viewer))
        .exclude(hidden_by__user=viewer)
        .select_related("reel_audio__audio__creator")
    )
