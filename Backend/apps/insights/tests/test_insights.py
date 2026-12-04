from datetime import timedelta

import pytest
from django.utils import timezone

from apps.insights.models import PostView
from apps.insights.tasks import purge_post_views
from apps.posts.models import Post
from apps.social_graph.services import follow

pytestmark = pytest.mark.django_db
API = "/api/v1"


def test_views_count_each_person_once_and_only_visible_posts(make_user, client_for, create_post):
    author, fan, other = make_user("author"), make_user("fan"), make_user("other")
    locked = make_user("locked", is_private=True)
    post = create_post(author, "sunset")
    secret = create_post(locked, "followers only")
    own = create_post(fan, "my own")
    c = client_for(fan)
    res = c.post(f"{API}/views/", {"post_ids": [post["id"], secret["id"], own["id"]], "source": "feed"}, format="json")
    assert res.status_code == 200 and res.json() == {"counted": 1}
    assert c.post(f"{API}/views/", {"post_ids": [post["id"]]}, format="json").json() == {"counted": 0}
    client_for(other).post(f"{API}/views/", {"post_ids": [post["id"]], "source": "explore"}, format="json")
    assert Post.objects.get(pk=post["id"]).view_count == 2
    assert Post.objects.get(pk=secret["id"]).view_count == 0 and Post.objects.get(pk=own["id"]).view_count == 0


def test_who_sees_the_counts(make_user, client_for, create_post):
    author, viewer = make_user("author"), make_user("viewer")
    post = create_post(author, "photo")
    reel = create_post(author, "reel")
    Post.objects.filter(pk=reel["id"]).update(kind=Post.Kind.REEL, view_count=7, share_count=3)
    Post.objects.filter(pk=post["id"]).update(view_count=5, share_count=2)
    theirs = client_for(viewer).get(f"{API}/posts/{post['id']}/").json()
    assert theirs["view_count"] is None and theirs["share_count"] is None
    their_reel = client_for(viewer).get(f"{API}/posts/{reel['id']}/").json()
    assert their_reel["view_count"] == 7 and their_reel["share_count"] is None  # reel plays are public
    mine = client_for(author).get(f"{API}/posts/{post['id']}/").json()
    assert mine["view_count"] == 5 and mine["share_count"] == 2


def test_shares_from_chats_and_the_share_sheet(make_user, client_for, create_post):
    author, fan = make_user("author"), make_user("fan")
    make_user("friend")
    post = create_post(author, "share me")
    c = client_for(fan)
    res = c.post(f"{API}/posts/{post['id']}/share/", {"channel": "external"}, format="json")
    assert res.status_code == 200 and post["id"] in res.json()["share_url"]
    c.post(f"{API}/posts/{post['id']}/share/", {"channel": "external"}, format="json")  # same channel again
    conv = c.post(f"{API}/conversations/direct/", {"username": "friend"}).json()
    sent = c.post(f"{API}/conversations/{conv['id']}/messages/", {"shared_post_id": post["id"]}, format="json")
    assert sent.status_code == 201
    assert Post.objects.get(pk=post["id"]).share_count == 2  # external + message, each once
    client_for(author).post(f"{API}/posts/{post['id']}/share/", {"channel": "copy_link"}, format="json")
    assert Post.objects.get(pk=post["id"]).share_count == 2  # the author's own shares don't count
    bad = c.post(f"{API}/posts/{post['id']}/share/", {"channel": "message"}, format="json")
    assert bad.status_code == 400  # chat shares are counted by sending the message


def test_insights_are_for_the_author_only(make_user, client_for, create_post):
    author, follower, stranger = make_user("author"), make_user("follower"), make_user("stranger")
    follow(follower, author)
    post = create_post(author, "stats")
    client_for(follower).post(f"{API}/views/", {"post_ids": [post["id"]], "source": "feed"}, format="json")
    client_for(stranger).post(f"{API}/views/", {"post_ids": [post["id"]], "source": "explore"}, format="json")
    client_for(stranger).post(f"{API}/posts/{post['id']}/save/")
    client_for(stranger).post(f"{API}/posts/{post['id']}/share/", {"channel": "copy_link"}, format="json")
    body = client_for(author).get(f"{API}/posts/{post['id']}/insights/").json()
    assert body["view_count"] == 2 and body["save_count"] == 1 and body["share_count"] == 1
    assert body["recent_views_by_source"] == {"feed": 1, "explore": 1}
    assert body["recent_views_from_followers"] == 1 and body["shares_by_channel"] == {"copy_link": 1}
    assert client_for(stranger).get(f"{API}/posts/{post['id']}/insights/").status_code == 403


def test_posts_you_have_seen_sink_in_home(make_user, client_for, create_post):
    me, a, b = make_user("me"), make_user("a_user"), make_user("b_user")
    follow(me, a)
    follow(me, b)
    newer = create_post(a, "newer")
    older = create_post(b, "older")
    Post.objects.filter(pk=older["id"]).update(created_at=timezone.now() - timedelta(hours=2))
    c = client_for(me)
    assert [p["id"] for p in c.get(f"{API}/feed/").json()["results"]] == [newer["id"], older["id"]]
    c.post(f"{API}/views/", {"post_ids": [newer["id"]], "source": "feed"}, format="json")
    order = [p["id"] for p in c.get(f"{API}/feed/", {"refresh": 1}).json()["results"]]
    assert order == [older["id"], newer["id"]]  # seen posts move down, they don't disappear


def test_view_records_expire_but_counts_stay(make_user, client_for, create_post, settings):
    settings.VIEW_RETENTION_DAYS = 90
    author, fan = make_user("author"), make_user("fan")
    post = create_post(author, "old")
    client_for(fan).post(f"{API}/views/", {"post_ids": [post["id"]]}, format="json")
    PostView.objects.update(last_viewed_at=timezone.now() - timedelta(days=91))
    assert purge_post_views() == 1
    assert Post.objects.get(pk=post["id"]).view_count == 1


def test_batches_are_capped(make_user, client_for):
    ids = [str(__import__("uuid").uuid4()) for _ in range(51)]
    res = client_for(make_user("fan")).post(f"{API}/views/", {"post_ids": ids}, format="json")
    assert res.status_code == 400
