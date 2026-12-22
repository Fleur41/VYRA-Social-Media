import uuid
from datetime import timedelta

import pytest
from django.utils import timezone

from apps.stories.models import Story
from apps.stories.tasks import purge_expired_stories

pytestmark = pytest.mark.django_db


@pytest.fixture
def post_story(client_for, image_file):
    def _post(user, **extra):
        res = client_for(user).post(
            "/api/v1/stories/", {"file": image_file(exif_gps=True), **extra}, format="multipart"
        )
        assert res.status_code == 201, res.content
        return res.json()

    return _post


def expire(story_id):
    Story.objects.filter(pk=story_id).update(expires_at=timezone.now() - timedelta(seconds=1))


def test_create_story_expires_in_24h(make_user, post_story):
    story = post_story(make_user())
    assert story["media_type"] == "image"
    assert story["is_own"] is True
    created = timezone.datetime.fromisoformat(story["created_at"])
    expires = timezone.datetime.fromisoformat(story["expires_at"])
    assert timedelta(hours=23, minutes=59) < expires - created <= timedelta(hours=24, seconds=1)


def test_sending_a_story_again_never_makes_a_second_one(make_user, post_story):
    user = make_user()
    assert post_story(user, client_id="phone-1")["id"] == post_story(user, client_id="phone-1")["id"]
    assert post_story(user)["id"] != post_story(user)["id"]


def test_expired_story_is_never_served(make_user, client_for, post_story):
    author, fan = make_user("author"), make_user("fan")
    client_for(fan).post("/api/v1/users/author/follow/")
    story = post_story(author)
    expire(story["id"])
    for client in (client_for(author), client_for(fan)):
        assert client.get(f"/api/v1/stories/{story['id']}/").status_code == 404
        assert client.get("/api/v1/users/author/stories/").json()["results"] == []
        assert client.get("/api/v1/stories/tray/").json() == []


def test_purge_task_deletes_expired_stories(make_user, post_story):
    keep = post_story(make_user("a"))
    gone = post_story(make_user("b"))
    expire(gone["id"])
    assert purge_expired_stories() == 1
    assert list(Story.objects.values_list("id", flat=True)) == [uuid.UUID(keep["id"])]


def test_private_account_stories_need_accepted_follow(make_user, client_for, post_story):
    owner, fan = make_user("owner", is_private=True), make_user("fan")
    story = post_story(owner)
    client_for(fan).post("/api/v1/users/owner/follow/")  # pending
    assert client_for(fan).get(f"/api/v1/stories/{story['id']}/").status_code == 404
    client_for(owner).post("/api/v1/me/follow-requests/fan/accept/")
    assert client_for(fan).get(f"/api/v1/stories/{story['id']}/").status_code == 200


def test_close_friends_story(make_user, client_for, post_story):
    author, friend, follower = make_user("author"), make_user("friend"), make_user("follower")
    client_for(friend).post("/api/v1/users/author/follow/")
    client_for(follower).post("/api/v1/users/author/follow/")
    client_for(author).post("/api/v1/users/friend/close-friend/")
    story = post_story(author, audience="close_friends")
    assert client_for(friend).get(f"/api/v1/stories/{story['id']}/").status_code == 200
    assert client_for(follower).get(f"/api/v1/stories/{story['id']}/").status_code == 404


def test_blocked_user_cannot_see_stories(make_user, client_for, post_story):
    author, troll = make_user("author"), make_user("troll")
    story = post_story(author)
    client_for(author).post("/api/v1/users/troll/block/")
    assert client_for(troll).get(f"/api/v1/stories/{story['id']}/").status_code == 404
    assert client_for(troll).get("/api/v1/users/author/stories/").status_code == 404


def test_tray_order_seen_state_and_mute(make_user, client_for, post_story):
    me, a, b, muted = make_user("me"), make_user("a"), make_user("b"), make_user("muted")
    client = client_for(me)
    for name in ("a", "b", "muted"):
        client.post(f"/api/v1/users/{name}/follow/")
    client.post("/api/v1/users/muted/mute/")
    a_story = post_story(a)
    post_story(b)
    post_story(muted)
    post_story(me)
    client.post(f"/api/v1/stories/{a_story['id']}/view/")
    tray = client.get("/api/v1/stories/tray/").json()
    assert [(t["user"]["username"], t["has_unseen"]) for t in tray] == [("me", False), ("b", True), ("a", False)]


def test_views_and_viewers_are_author_only(make_user, client_for, post_story):
    author, v1, v2 = make_user("author"), make_user("v1"), make_user("v2")
    story = post_story(author)
    for v in (v1, v2):
        client_for(v).post(f"/api/v1/stories/{story['id']}/view/")
    client_for(v1).post(f"/api/v1/stories/{story['id']}/view/")  # counted once
    client_for(author).post(f"/api/v1/stories/{story['id']}/view/")  # own view not counted
    client_for(v1).post(f"/api/v1/stories/{story['id']}/react/", {"emoji": "🔥"})

    viewers = client_for(author).get(f"/api/v1/stories/{story['id']}/viewers/").json()["results"]
    assert {(x["user"]["username"], x["reaction"]) for x in viewers} == {("v1", "🔥"), ("v2", None)}
    assert client_for(author).get(f"/api/v1/stories/{story['id']}/").json()["view_count"] == 2
    assert client_for(v1).get(f"/api/v1/stories/{story['id']}/").json()["view_count"] is None
    assert client_for(v1).get(f"/api/v1/stories/{story['id']}/viewers/").status_code == 403


def test_reactions_rules(make_user, client_for, post_story):
    author, fan = make_user("author"), make_user("fan")
    story = post_story(author)
    url = f"/api/v1/stories/{story['id']}/react/"
    assert client_for(fan).post(url, {"emoji": "💩"}).status_code == 400
    assert client_for(author).post(url, {"emoji": "🔥"}).status_code == 400
    assert client_for(fan).post(url, {"emoji": "❤️"}).json()["emoji"] == "❤️"
    assert client_for(fan).post(url, {"emoji": "😂"}).json()["emoji"] == "😂"  # replaces
    detail = f"/api/v1/stories/{story['id']}/"
    assert client_for(fan).get(detail).json()["viewer_reaction"] == "😂"
    assert client_for(author).get(detail).json()["viewer_reaction"] is None
    client_for(fan).delete(url)
    assert client_for(fan).get(detail).json()["viewer_reaction"] is None
    no_reacts = post_story(author, allow_reactions=False)
    assert client_for(fan).post(f"/api/v1/stories/{no_reacts['id']}/react/", {"emoji": "🔥"}).status_code == 403


def test_only_author_can_delete(make_user, client_for, post_story):
    author, fan = make_user("author"), make_user("fan")
    story = post_story(author)
    assert client_for(fan).delete(f"/api/v1/stories/{story['id']}/").status_code == 403
    assert client_for(author).delete(f"/api/v1/stories/{story['id']}/").status_code == 204
    assert not Story.objects.exists()


def test_story_image_exif_is_stripped(make_user, post_story):
    import io

    from PIL import Image

    post_story(make_user())
    with Image.open(io.BytesIO(Story.objects.get().media.read())) as img:
        assert not img.getexif()
