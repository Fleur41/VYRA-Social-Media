import pytest
from django.core.files.base import ContentFile
from django.db import connection
from django.test.utils import CaptureQueriesContext

from apps.posts.models import Post, PostMedia

pytestmark = pytest.mark.django_db


def _with_picture(user, post_id, name="first.jpg", position=0):
    return PostMedia.objects.create(
        owner=user,
        post_id=post_id,
        media_type=PostMedia.MediaType.IMAGE,
        position=position,
        file=ContentFile(b"jpeg", name=name),
    )


def test_a_like_shows_the_posts_first_picture_while_it_can_be_seen(make_user, client_for, create_post):
    me, fan = make_user("me"), make_user("fan")
    post = create_post(me)
    _with_picture(me, post["id"], "second.jpg", position=1)
    first = _with_picture(me, post["id"], "first.jpg", position=0)
    client_for(fan).post(f"/api/v1/posts/{post['id']}/like/")
    [like] = client_for(me).get("/api/v1/notifications/").json()["results"]
    assert like["post_thumbnail_url"].endswith(first.file.name)
    assert like["follow_state"] is None

    # Archived, it is out of sight, so is its picture.
    Post.objects.filter(pk=post["id"]).update(is_archived=True)
    [like] = client_for(me).get("/api/v1/notifications/").json()["results"]
    assert like["post_thumbnail_url"] is None


def test_a_post_without_pictures_has_none(make_user, client_for, create_post):
    me, fan = make_user("me"), make_user("fan")
    post = create_post(me)
    client_for(fan).post(f"/api/v1/posts/{post['id']}/like/")
    [like] = client_for(me).get("/api/v1/notifications/").json()["results"]
    assert like["post_thumbnail_url"] is None


def test_a_follow_says_whether_you_follow_back(make_user, client_for):
    me, fan, shy = make_user("me"), make_user("fan"), make_user("shy")
    shy.is_private = True
    shy.save(update_fields=["is_private"])
    client_for(fan).post("/api/v1/users/me/follow/")
    client_for(shy).post("/api/v1/users/me/follow/")
    client = client_for(me)

    def states():
        items = client.get("/api/v1/notifications/").json()["results"]
        return {n["actor"]["username"]: n["follow_state"] for n in items}

    assert states() == {"fan": "none", "shy": "none"}
    client.post("/api/v1/users/fan/follow/")
    client.post("/api/v1/users/shy/follow/")
    assert states() == {"fan": "following", "shy": "pending"}


def test_more_rows_dont_mean_more_queries(make_user, client_for, create_post):
    me = make_user("me")
    post = create_post(me)
    _with_picture(me, post["id"])
    client = client_for(me)

    def count():
        with CaptureQueriesContext(connection) as queries:
            assert client.get("/api/v1/notifications/").status_code == 200
        return len(queries)

    fans = [make_user(f"fan{i}") for i in range(4)]
    client_for(fans[0]).post(f"/api/v1/posts/{post['id']}/like/")
    client_for(fans[0]).post("/api/v1/users/me/follow/")
    few = count()
    for fan in fans[1:]:
        client_for(fan).post(f"/api/v1/posts/{post['id']}/like/")
        client_for(fan).post("/api/v1/users/me/follow/")
    assert count() == few
