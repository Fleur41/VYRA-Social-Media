from datetime import timedelta

import pytest
from django.utils import timezone

from apps.posts.models import Post
from apps.posts.services import create_post, upload_media


@pytest.fixture
def seeded_topics(db):
    """Re-run the topic seed migration: transactional tests elsewhere flush migration-seeded rows."""
    import importlib

    from django.apps import apps

    importlib.import_module("apps.search.migrations.0003_seed_topics").seed(apps, None)


@pytest.fixture
def post_as(image_file):
    """Create a post through the real services, optionally with a photo, likes and an age."""

    def _post(author, caption, *, photo=True, likes=0, hours_ago=0, **fields):
        media_ids = [upload_media(owner=author, file=image_file()).pk] if photo else []
        post = create_post(author=author, caption=caption, media_ids=media_ids, **fields)
        updates = {"like_count": likes}
        if hours_ago:
            updates["created_at"] = timezone.now() - timedelta(hours=hours_ago)
        Post.objects.filter(pk=post.pk).update(**updates)
        post.refresh_from_db()
        return post

    return _post
