from datetime import timedelta

import pytest
from django.utils import timezone

from apps.accounts.models import UserSettings
from apps.social_graph.services import accept_request, block
from apps.stories.models import Story
from apps.stories.tasks import purge_expired_stories

pytestmark = pytest.mark.django_db
API = "/api/v1"


@pytest.fixture
def story(client_for, image_file):
    def _story(user, **extra):
        res = client_for(user).post(f"{API}/stories/", {"file": image_file(), **extra}, format="multipart")
        assert res.status_code == 201, res.content
        return res.json()["id"]

    return _story


def expire(*ids):
    Story.objects.filter(pk__in=ids).update(expires_at=timezone.now() - timedelta(minutes=1))


def test_highlight_keeps_stories_past_24_hours(make_user, client_for, story):
    me, fan = make_user("me_user"), make_user("fan")
    kept, gone = story(me), story(me)
    c = client_for(me)
    res = c.post(f"{API}/highlights/", {"title": "Lamu trip", "story_ids": [kept]}, format="json")
    assert res.status_code == 201
    body = res.json()
    assert body["title"] == "Lamu trip" and body["story_count"] == 1 and body["cover_url"]
    expire(kept, gone)
    assert purge_expired_stories() == 1  # only the story outside the highlight
    assert Story.objects.filter(pk=kept).exists() and not Story.objects.filter(pk=gone).exists()

    circles = client_for(fan).get(f"{API}/users/me_user/highlights/").json()
    assert [h["title"] for h in circles] == ["Lamu trip"]
    watched = client_for(fan).get(f"{API}/highlights/{body['id']}/").json()
    assert [s["id"] for s in watched["stories"]] == [kept]
    assert watched["stories"][0]["view_count"] is None  # view counts stay the owner's
    # The expired story isn't served as a regular story, only through the highlight.
    assert client_for(fan).get(f"{API}/stories/{kept}/").status_code == 404


def test_archive_setting_keeps_expired_stories_privately(make_user, client_for, story):
    me = make_user("me_user")
    UserSettings.objects.filter(user=me).update(archive_stories=True)
    old = story(me)
    expire(old)
    assert purge_expired_stories() == 0
    c = client_for(me)
    assert [s["id"] for s in c.get(f"{API}/me/stories/archive/").json()["results"]] == [old]
    created = c.post(f"{API}/highlights/", {"title": "Later", "story_ids": [old]}, format="json")
    assert created.status_code == 201
    other = make_user("other")
    assert client_for(other).get(f"{API}/me/stories/archive/").json()["results"] == []


def test_removing_the_last_reference_lets_the_story_go(make_user, client_for, story):
    me = make_user("me_user")
    a, b = story(me), story(me)
    c = client_for(me)
    h = c.post(f"{API}/highlights/", {"title": "Two", "story_ids": [a, b], "cover_story_id": b}, format="json").json()
    expire(a, b)
    assert c.delete(f"{API}/highlights/{h['id']}/stories/{b}/").status_code == 204
    assert not Story.objects.filter(pk=b).exists()  # expired, in no highlight, no archive: deleted now
    detail = c.get(f"{API}/highlights/{h['id']}/").json()
    assert [s["id"] for s in detail["stories"]] == [a] and detail["cover_url"]
    assert c.delete(f"{API}/highlights/{h['id']}/").status_code == 204
    assert not Story.objects.filter(pk=a).exists()


def test_rename_reorder_and_add(make_user, client_for, story):
    me = make_user("me_user")
    a, b, extra = story(me), story(me), story(me)
    c = client_for(me)
    h = c.post(f"{API}/highlights/", {"title": "Old", "story_ids": [a, b]}, format="json").json()
    res = c.patch(f"{API}/highlights/{h['id']}/", {"title": "New", "story_ids": [b, a]}, format="json")
    assert res.json()["title"] == "New" and [s["id"] for s in res.json()["stories"]] == [b, a]
    res = c.post(f"{API}/highlights/{h['id']}/stories/", {"story_ids": [extra, a]}, format="json")
    assert [s["id"] for s in res.json()["stories"]] == [b, a, extra]


def test_only_your_own_stories_and_only_you_can_edit(make_user, client_for, story):
    me, other = make_user("me_user"), make_user("other")
    theirs, mine = story(other), story(me)
    c = client_for(me)
    bad = c.post(f"{API}/highlights/", {"title": "Stolen", "story_ids": [theirs]}, format="json")
    assert bad.status_code == 400
    h = c.post(f"{API}/highlights/", {"title": "Mine", "story_ids": [mine]}, format="json").json()
    o = client_for(other)
    assert o.patch(f"{API}/highlights/{h['id']}/", {"title": "x"}, format="json").status_code == 403
    assert o.delete(f"{API}/highlights/{h['id']}/").status_code == 403


def test_highlights_follow_profile_and_close_friends_privacy(make_user, client_for, story):
    owner = make_user("owner", is_private=True)
    follower, friend, stranger, troll = (
        make_user("follower"),
        make_user("friend"),
        make_user("stranger"),
        make_user("troll"),
    )
    for user in (follower, friend):
        client_for(user).post(f"{API}/users/owner/follow/")
        accept_request(owner, user)
    client_for(owner).post(f"{API}/users/friend/close-friend/")
    public_story, cf_story = story(owner), story(owner, audience="close_friends")
    c = client_for(owner)
    mixed = c.post(f"{API}/highlights/", {"title": "Mixed", "story_ids": [cf_story, public_story]}, format="json")
    only_cf = c.post(f"{API}/highlights/", {"title": "Inner", "story_ids": [cf_story]}, format="json")
    block(owner, troll)

    def titles(user):
        return [h["title"] for h in client_for(user).get(f"{API}/users/owner/highlights/").json()]

    assert titles(friend) == ["Mixed", "Inner"]
    assert titles(follower) == ["Mixed"]  # close-friends-only highlight is invisible to them
    follower_view = client_for(follower).get(f"{API}/highlights/{mixed.json()['id']}/").json()
    assert [s["id"] for s in follower_view["stories"]] == [public_story] and follower_view["story_count"] == 1
    assert client_for(follower).get(f"{API}/highlights/{only_cf.json()['id']}/").status_code == 404
    assert client_for(stranger).get(f"{API}/users/owner/highlights/").status_code == 403
    assert client_for(troll).get(f"{API}/users/owner/highlights/").status_code == 404
    assert titles(owner) == ["Mixed", "Inner"]
