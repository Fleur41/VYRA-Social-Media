from datetime import timedelta

import pytest
from django.utils import timezone

from apps.accounts.models import UserSettings
from apps.interactions.models import PostHide
from apps.posts.models import Post
from apps.social_graph.services import follow

pytestmark = pytest.mark.django_db
API = "/api/v1"


@pytest.fixture
def post_at(create_post):
    """A post by `user`, `hours` old, with `likes` likes."""

    def _post(user, caption, *, hours=1, likes=0, **fields):
        post = create_post(user, caption, **fields)
        Post.objects.filter(pk=post["id"]).update(created_at=timezone.now() - timedelta(hours=hours), like_count=likes)
        return post["id"]

    return _post


def personalize(user, on=True, **fields):
    prefs = UserSettings.objects.get(user=user)
    prefs.personalization_enabled = on
    for key, value in fields.items():
        setattr(prefs, key, value)
    prefs.save()  # through save() so cached rankings are dropped, like a PATCH would


def ids(res):
    return [r["id"] for r in res.json()["results"]]


def test_home_is_mostly_fresh_and_engagement_cannot_bury_it(make_user, client_for, post_at):
    me, a, b = make_user("me"), make_user("a_user"), make_user("b_user")
    follow(me, a)
    follow(me, b)
    viral = post_at(a, "viral but two days old", hours=48, likes=1000)
    fresh = post_at(b, "fresh and quiet", hours=1)
    res = client_for(me).get(f"{API}/feed/")
    assert res.status_code == 200
    assert ids(res) == [fresh, viral]
    assert res.json()["results"][0]["reason"] == "From an account you follow"


def test_activity_shapes_home_only_with_personalization(make_user, client_for, post_at):
    me, close, other = make_user("me"), make_user("close"), make_user("other")
    follow(me, close)
    follow(me, other)
    c = client_for(me)
    for i in range(2):
        old = post_at(close, f"older {i}", hours=200)
        c.post(f"{API}/posts/{old}/like/")
        c.post(f"{API}/posts/{old}/comments/", {"body": "love it"})
    theirs = post_at(close, "close friend's post", hours=6)
    newer = post_at(other, "slightly newer", hours=4)

    first_two = ids(c.get(f"{API}/feed/"))[:2]
    assert first_two == [newer, theirs]  # personalization off: recency decides

    personalize(me)
    res = c.get(f"{API}/feed/")
    assert ids(res)[:2] == [theirs, newer]
    assert res.json()["results"][0]["reason"] == "You often interact with @close"


def test_not_interested_shows_an_account_less(make_user, client_for, post_at):
    me, meh, other = make_user("me"), make_user("meh"), make_user("other")
    follow(me, meh)
    follow(me, other)
    personalize(me)
    c = client_for(me)
    c.post(f"{API}/posts/{post_at(meh, 'not for me', hours=30)}/hide/")
    theirs = post_at(meh, "another one", hours=2)
    older = post_at(other, "a bit older", hours=3)
    assert ids(c.get(f"{API}/feed/")) == [older, theirs]


def test_one_account_cannot_take_over_home(make_user, client_for, post_at):
    me, loud, quiet = make_user("me"), make_user("loud"), make_user("quiet")
    follow(me, loud)
    follow(me, quiet)
    loud_posts = [post_at(loud, f"loud {i}", hours=1 + i * 0.1) for i in range(3)]
    quiet_posts = [post_at(quiet, f"quiet {i}", hours=5 + i) for i in range(2)]
    order = ids(client_for(me).get(f"{API}/feed/"))
    authors = ["loud" if pk in loud_posts else "quiet" for pk in order]
    assert authors == ["loud", "quiet", "loud", "quiet", "loud"]
    assert set(order) == set(loud_posts + quiet_posts)


def test_latest_order_setting_and_parameter(make_user, client_for, post_at):
    me, a = make_user("me"), make_user("a_user")
    follow(me, a)
    older = post_at(a, "older", hours=3, likes=50)
    newer = post_at(a, "newer", hours=1)
    c = client_for(me)
    assert ids(c.get(f"{API}/feed/", {"order": "latest"})) == [newer, older]
    c.patch(f"{API}/me/settings/", {"home_feed_order": "latest"}, format="json")
    res = c.get(f"{API}/feed/")
    assert ids(res) == [newer, older] and res.json()["results"][0]["reason"] == ""


def test_reset_forgets_past_activity_immediately(make_user, client_for, post_at):
    me, close, other = make_user("me"), make_user("close"), make_user("other")
    follow(me, close)
    follow(me, other)
    personalize(me, interests=["travel"])
    c = client_for(me)
    old = post_at(close, "older", hours=100)
    c.post(f"{API}/posts/{old}/like/")
    c.post(f"{API}/posts/{old}/comments/", {"body": "nice"})
    c.post(f"{API}/posts/{post_at(other, 'nope', hours=50)}/hide/")
    theirs = post_at(close, "close", hours=6)
    newer = post_at(other, "newer", hours=4)
    assert ids(c.get(f"{API}/feed/"))[:2] == [theirs, newer]

    res = c.post(f"{API}/me/recommendations/reset/", {"clear_not_interested": True}, format="json")
    assert res.status_code == 200
    body = res.json()
    assert body["recommendations_reset_at"] and body["accounts_with_activity"] == 0
    assert body["not_interested_count"] == 0 and body["interests"] == ["travel"]  # interests kept by default
    assert not PostHide.objects.filter(user=me).exists()
    assert ids(c.get(f"{API}/feed/"))[:2] == [newer, theirs]  # no ?refresh needed


def test_reels_are_ranked_with_reasons_and_latest_keeps_own(make_user, client_for, post_at):
    me, friend, stranger = make_user("me"), make_user("friend"), make_user("stranger")
    follow(me, friend)
    mine = post_at(me, "my reel", hours=1)
    friends = post_at(friend, "friend's reel", hours=5, likes=5)
    popular = post_at(stranger, "popular reel", hours=5, likes=6)
    Post.objects.filter(pk__in=[mine, friends, popular]).update(kind=Post.Kind.REEL)
    c = client_for(me)
    res = c.get(f"{API}/reels/")
    assert ids(res) == [friends, popular]  # your own reels aren't recommended back to you
    assert [r["reason"] for r in res.json()["results"]] == ["From an account you follow", "Suggested for you"]
    assert "audio" in res.json()["results"][0]
    assert mine in ids(c.get(f"{API}/reels/", {"order": "latest"}))


def test_why_am_i_seeing_this(make_user, client_for, create_post):
    me, friend, hidden = make_user("me"), make_user("friend"), make_user("hidden_acc", is_private=True)
    follow(me, friend)
    post = create_post(friend, "Beach day #travel")
    c = client_for(me)
    res = c.get(f"{API}/posts/{post['id']}/why/")
    assert res.status_code == 200
    reasons = res.json()["reasons"]
    assert "You follow @friend." in reasons
    assert "Personalization is off, so your interests and activity aren't used." in reasons
    personalize(me, interests=["Travel"])
    reasons = c.get(f"{API}/posts/{post['id']}/why/").json()["reasons"]
    assert "It's tagged #travel, one of your interests." in reasons
    private = create_post(hidden, "secret")
    assert c.get(f"{API}/posts/{private['id']}/why/").status_code == 404
    mine = create_post(me, "mine")
    assert c.get(f"{API}/posts/{mine['id']}/why/").json()["reasons"] == ["This is your post."]


def test_recommendation_summary_lists_what_is_never_used(make_user, client_for):
    me = make_user("me")
    body = client_for(me).get(f"{API}/me/recommendations/").json()
    assert body["personalization_enabled"] is False and body["home_feed_order"] == "ranked"
    assert "Your private messages" in body["never_used"]
    assert body["activity_considered_since"] is None
