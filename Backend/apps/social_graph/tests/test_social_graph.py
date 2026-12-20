import pytest

from apps.notifications.models import Notification
from apps.social_graph.models import Block, CloseFriend, Follow

pytestmark = pytest.mark.django_db


def test_follow_public_account_is_immediate_and_idempotent(make_user, client_for):
    a, b = make_user("a"), make_user("b")
    client = client_for(a)
    assert client.post("/api/v1/users/b/follow/").json() == {"follow_status": "following"}
    assert client.post("/api/v1/users/b/follow/").json() == {"follow_status": "following"}
    assert Follow.objects.filter(follower=a, following=b).count() == 1
    assert Notification.objects.filter(recipient=b, verb="follow").count() == 1


def test_cannot_follow_self(make_user, client_for):
    make_user("a")
    from apps.accounts.models import User

    res = client_for(User.objects.get(username="a")).post("/api/v1/users/a/follow/")
    assert res.status_code == 400


def test_private_account_follow_request_flow(make_user, client_for):
    owner, fan = make_user("owner", is_private=True), make_user("fan")
    assert client_for(fan).post("/api/v1/users/owner/follow/").json()["follow_status"] == "pending"
    assert Notification.objects.filter(recipient=owner, verb="follow_request").exists()

    # pending follower cannot see content lists
    assert client_for(fan).get("/api/v1/users/owner/followers/").status_code == 403
    assert client_for(fan).get("/api/v1/users/owner/posts/").status_code == 403

    reqs = client_for(owner).get("/api/v1/me/follow-requests/").json()["results"]
    assert [r["user"]["username"] for r in reqs] == ["fan"]
    assert client_for(owner).post("/api/v1/me/follow-requests/fan/accept/").status_code == 204
    assert Follow.objects.get(follower=fan).status == "accepted"
    assert Notification.objects.filter(recipient=fan, verb="follow_accepted").exists()
    assert not Notification.objects.filter(recipient=owner, verb="follow_request").exists()
    assert client_for(fan).get("/api/v1/users/owner/posts/").status_code == 200


def test_reject_and_cancel_follow_request(make_user, client_for):
    owner, fan = make_user("owner", is_private=True), make_user("fan")
    client_for(fan).post("/api/v1/users/owner/follow/")
    assert client_for(owner).post("/api/v1/me/follow-requests/fan/reject/").status_code == 204
    assert not Follow.objects.exists()
    assert client_for(owner).post("/api/v1/me/follow-requests/fan/reject/").status_code == 404

    client_for(fan).post("/api/v1/users/owner/follow/")
    assert client_for(fan).delete("/api/v1/users/owner/follow/").json() == {"follow_status": "none"}
    assert not Follow.objects.exists()
    assert not Notification.objects.filter(verb="follow_request").exists()


def test_followers_and_following_lists(make_user, client_for):
    a, b, c = make_user("a"), make_user("b"), make_user("c")
    client_for(b).post("/api/v1/users/a/follow/")
    client_for(c).post("/api/v1/users/a/follow/")
    client_for(a).post("/api/v1/users/c/follow/")
    followers = client_for(b).get("/api/v1/users/a/followers/").json()["results"]
    assert {f["user"]["username"] for f in followers} == {"b", "c"}
    following = client_for(b).get("/api/v1/users/a/following/").json()["results"]
    assert [f["user"]["username"] for f in following] == ["c"]


def test_lists_say_whether_the_viewer_follows_each_person(make_user, client_for):
    a, b, c, d = make_user("a"), make_user("b"), make_user("c"), make_user("d", is_private=True)
    for fan in (b, c, d):
        client_for(fan).post("/api/v1/users/a/follow/")
    client_for(a).post("/api/v1/users/d/follow/")  # private: a request
    viewer = client_for(b)
    viewer.post("/api/v1/users/c/follow/")
    followers = viewer.get("/api/v1/users/a/followers/").json()["results"]
    assert {f["user"]["username"]: f["follow_status"] for f in followers} == {
        "b": "none",
        "c": "following",
        "d": "none",
    }
    following = client_for(a).get("/api/v1/users/a/following/").json()["results"]
    assert [(f["user"]["username"], f["follow_status"]) for f in following] == []
    assert {
        f["user"]["username"]: f["follow_status"]
        for f in client_for(a).get("/api/v1/users/a/followers/").json()["results"]
    } == {
        "b": "none",
        "c": "none",
        "d": "pending",
    }


def test_remove_follower(make_user, client_for):
    a, b = make_user("a"), make_user("b")
    client_for(b).post("/api/v1/users/a/follow/")
    assert client_for(a).delete("/api/v1/me/followers/b/").status_code == 204
    assert not Follow.objects.exists()


def test_block_removes_edges_and_hides_profile(make_user, client_for):
    a, b = make_user("a"), make_user("b")
    client_for(a).post("/api/v1/users/b/follow/")
    client_for(b).post("/api/v1/users/a/follow/")
    client_for(a).post("/api/v1/users/b/close-friend/")
    assert client_for(a).post("/api/v1/users/b/block/").status_code == 204
    assert not Follow.objects.exists()
    assert not CloseFriend.objects.exists()
    assert not Notification.objects.filter(recipient__in=[a, b], actor__in=[a, b]).exists()

    # the blocked user can't see or follow the blocker
    assert client_for(b).get("/api/v1/users/a/").status_code == 404
    assert client_for(b).post("/api/v1/users/a/follow/").status_code == 404
    # the blocker sees the profile (to unblock) but can't follow until unblocking
    profile = client_for(a).get("/api/v1/users/b/").json()
    assert profile["relationship"]["is_blocked"] is True
    assert profile["can_view_content"] is False
    assert client_for(a).post("/api/v1/users/b/follow/").status_code == 403

    assert [x["user"]["username"] for x in client_for(a).get("/api/v1/me/blocked/").json()["results"]] == ["b"]
    assert client_for(a).delete("/api/v1/users/b/block/").status_code == 204
    assert not Block.objects.exists()
    assert client_for(b).get("/api/v1/users/a/").status_code == 200


def test_mute_and_close_friends_lists(make_user, client_for):
    a = make_user("a")
    make_user("b")
    client = client_for(a)
    client.post("/api/v1/users/b/mute/")
    client.post("/api/v1/users/b/close-friend/")
    assert [x["user"]["username"] for x in client.get("/api/v1/me/muted/").json()["results"]] == ["b"]
    assert [x["user"]["username"] for x in client.get("/api/v1/me/close-friends/").json()["results"]] == ["b"]
    client.delete("/api/v1/users/b/mute/")
    assert client.get("/api/v1/me/muted/").json()["results"] == []


def test_unknown_user_is_404(make_user, client_for):
    assert client_for(make_user()).post("/api/v1/users/ghost/follow/").status_code == 404


def test_profile_says_whether_you_muted_them_only_to_you(make_user, client_for):
    me, loud = make_user("me"), make_user("loud")
    client_for(me).post("/api/v1/users/loud/mute/")
    assert client_for(me).get("/api/v1/users/loud/").json()["relationship"]["is_muted"] is True
    assert client_for(loud).get("/api/v1/users/me/").json()["relationship"]["is_muted"] is False


def test_unmuting_shows_them_in_the_feed_at_once(make_user, client_for, create_post):
    me, loud = make_user("me"), make_user("loud")
    client = client_for(me)
    client.post("/api/v1/users/loud/follow/")
    create_post(loud, "hello")
    client.post("/api/v1/users/loud/mute/")
    assert client.get("/api/v1/feed/").json()["results"] == []
    client.delete("/api/v1/users/loud/mute/")
    # Without asking for a fresh ranking.
    assert [p["caption"] for p in client.get("/api/v1/feed/").json()["results"]] == ["hello"]
