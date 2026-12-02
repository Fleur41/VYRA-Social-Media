"""
Visual index abstraction. The MVP scans fingerprints of recent public media in
Python (fine for tens of thousands of items). For scale, implement
`VisualIndex` with image embeddings in pgvector or a vector DB — the API and
privacy filtering stay the same.
"""

from dataclasses import dataclass

from django.conf import settings

from apps.posts.models import Post, PostMedia

from .hashing import hamming


@dataclass(frozen=True)
class Match:
    media_id: str
    post_id: str
    distance: int


class VisualIndex:
    def search(self, fingerprint, candidates, limit):
        raise NotImplementedError


class PHashIndex(VisualIndex):
    def search(self, fingerprint, candidates, limit):
        max_distance = settings.VISUAL_SEARCH_MAX_DISTANCE
        best = {}
        for media_id, post_id, phash in candidates.values_list("id", "post_id", "phash").iterator():
            d = hamming(fingerprint, phash)
            if d <= max_distance and (post_id not in best or d < best[post_id].distance):
                best[post_id] = Match(str(media_id), str(post_id), d)
        return sorted(best.values(), key=lambda m: (m.distance, m.post_id))[:limit]


def candidate_media(visible_posts, exclude_post_id=None):
    """Only fingerprints of media in posts the viewer may see, newest first, capped."""
    qs = (
        PostMedia.objects.filter(post__in=visible_posts.filter(visibility=Post.Visibility.PUBLIC))
        .exclude(phash="")
        .order_by("-created_at")
    )
    if exclude_post_id:
        qs = qs.exclude(post_id=exclude_post_id)
    ids = list(qs.values_list("id", flat=True)[: settings.VISUAL_SEARCH_CANDIDATES])
    return PostMedia.objects.filter(id__in=ids)


def get_index() -> VisualIndex:
    return PHashIndex()
