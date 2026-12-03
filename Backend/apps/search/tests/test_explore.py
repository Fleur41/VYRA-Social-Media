import pytest

from apps.accounts.models import UserSettings
from apps.posts.models import Post
from apps.search.explore import diversify
from apps.social_graph.services import follow

pytestmark = pytest.mark.django_db
API = "/api/v1"


def ids(res):
    return [r["id"] for r in res.json()["results"]]


def test_for_you_shows_public_visual_posts_from_others_only(make_user, client_for, post_as):
    viewer, creator = make_user("viewer"), make_user("creator")
    shown = post_as(creator, "Lamu dhow at golden hour", likes=10)
    post_as(viewer, "my own photo", likes=100)  # never your own
    post_as(creator, "just words, no picture", photo=False, likes=100)  # grid needs media
    post_as(make_user("locked", is_private=True), "private photo", likes=100)
    post_as(creator, "followers only", visibility=Post.Visibility.FOLLOWERS, likes=100)
    muted = post_as(make_user("muted_one"), "muted photo", likes=100)
    hidden = post_as(make_user("hidden_one"), "hidden photo", likes=100)
    c = client_for(viewer)
    c.post(f"{API}/users/muted_one/mute/")
    c.post(f"{API}/posts/{hidden.pk}/hide/")
    res = c.get(f"{API}/explore/")
    assert res.status_code == 200
    assert ids(res) == [str(shown.pk)]
    assert res.json()["results"][0]["reason"] == "Popular on VYRA"
    assert str(muted.pk) not in ids(res)


def test_engagement_and_recency_both_count(make_user, client_for, post_as):
    viewer = make_user("viewer")
    old_hit = post_as(make_user("a"), "old but loved", likes=50, hours_ago=24 * 10)
    fresh_hit = post_as(make_user("b"), "fresh and loved", likes=40, hours_ago=1)
    fresh_quiet = post_as(make_user("c"), "fresh and quiet", likes=0, hours_ago=1)
    post_as(make_user("d"), "too old for explore", likes=500, hours_ago=24 * 30)
    order = ids(client_for(viewer).get(f"{API}/explore/"))
    assert order == [str(fresh_hit.pk), str(fresh_quiet.pk), str(old_hit.pk)]


def test_interests_boost_only_with_personalization_on(make_user, client_for, post_as):
    viewer = make_user("viewer")
    music = post_as(make_user("dj"), "New mix out #afrobeats", likes=5)
    other = post_as(make_user("chef"), "Pilau recipe #food", likes=8)
    prefs = UserSettings.objects.get(user=viewer)
    prefs.interests, prefs.personalization_enabled = ["Afrobeats"], True
    prefs.save()
    res = client_for(viewer).get(f"{API}/explore/")
    assert ids(res) == [str(music.pk), str(other.pk)]
    assert res.json()["results"][0]["reason"] == "Because you're interested in #afrobeats"
    prefs.personalization_enabled = False
    prefs.save()
    assert ids(client_for(viewer).get(f"{API}/explore/", {"refresh": 1})) == [str(other.pk), str(music.pk)]


def test_accounts_you_follow_rank_lower_but_stay(make_user, client_for, post_as):
    viewer, friend = make_user("viewer"), make_user("friend")
    follow(viewer, friend)
    theirs = post_as(friend, "friend's photo", likes=10)
    stranger = post_as(make_user("stranger"), "stranger's photo", likes=7)
    res = client_for(viewer).get(f"{API}/explore/")
    assert ids(res) == [str(stranger.pk), str(theirs.pk)]
    assert res.json()["results"][1]["reason"] == "From an account you follow"


def test_one_creator_cannot_fill_the_grid():
    rows = [{"author_id": "star", "n": i} for i in range(4)] + [{"author_id": f"u{i}", "n": 10 + i} for i in range(3)]
    order = [r["author_id"] for r in diversify(rows)]
    assert order[:4] == ["star", "u0", "u1", "u2"]  # spaced out while alternatives exist
    assert order.count("star") == 4  # nothing dropped


def test_ranked_pages_are_stable_and_recheck_visibility(make_user, client_for, post_as):
    viewer = make_user("viewer")
    posts = [post_as(make_user(f"p{i}"), f"photo {i}", likes=10 - i) for i in range(5)]
    c = client_for(viewer)
    first = c.get(f"{API}/explore/", {"page_size": 2}).json()
    newcomer = post_as(make_user("newcomer"), "viral photo", likes=999)
    c.post(f"{API}/posts/{posts[2].pk}/hide/")  # hidden after ranking
    second = c.get(first["next"]).json()
    assert [r["id"] for r in second["results"]] == [str(posts[3].pk)]  # cached order, minus the hidden post
    assert str(newcomer.pk) in ids(c.get(f"{API}/explore/", {"refresh": 1}))


def test_trending_hashtags_need_several_accounts(make_user, client_for, post_as, settings):
    settings.TRENDING_MIN_ACCOUNTS = 3
    viewer = make_user("viewer")
    for name in ("a", "b", "c"):
        post_as(make_user(f"fan_{name}"), "Match day #harambeestars", likes=3)
    spammer = make_user("spammer")
    for i in range(6):
        post_as(spammer, f"buy now {i} #spamdeal")
    post_as(make_user("quiet", is_private=True), "#harambeestars from a private account")
    tags = client_for(viewer).get(f"{API}/explore/hashtags/").json()
    assert [t["name"] for t in tags] == ["harambeestars"]
    tag = tags[0]
    assert tag["post_count"] == 3 and tag["account_count"] == 3  # the private post isn't counted
    assert tag["cover_url"]


def test_trending_posts_favor_recent_activity(make_user, client_for, post_as, settings):
    settings.TRENDING_WINDOW_HOURS = 48
    viewer = make_user("viewer")
    recent = post_as(make_user("now"), "happening now", likes=20, hours_ago=2)
    post_as(make_user("then"), "last week's hit", likes=200, hours_ago=24 * 5)
    res = client_for(viewer).get(f"{API}/explore/trending/")
    assert ids(res) == [str(recent.pk)] and res.json()["results"][0]["reason"] == "Trending now"


def test_topics_are_seeded_and_filter_by_their_hashtags(make_user, client_for, post_as, seeded_topics):
    viewer = make_user("viewer")
    topics = client_for(viewer).get(f"{API}/explore/topics/").json()
    assert [t["slug"] for t in topics][:2] == ["music", "gaming"]
    gaming = post_as(make_user("gamer"), "Ranked grind tonight #esports")
    post_as(make_user("cook"), "Chapati day #food")
    res = client_for(viewer).get(f"{API}/explore/topics/gaming/")
    assert ids(res) == [str(gaming.pk)] and res.json()["results"][0]["reason"] == "Popular in Gaming"
    assert client_for(viewer).get(f"{API}/explore/topics/not-a-topic/").status_code == 404


def test_popular_reels_only_include_reels(make_user, client_for, post_as):
    viewer = make_user("viewer")
    reel = post_as(make_user("dancer"), "dance challenge", likes=10)
    Post.objects.filter(pk=reel.pk).update(kind=Post.Kind.REEL)
    post_as(make_user("photographer"), "still photo", likes=100)
    res = client_for(viewer).get(f"{API}/explore/reels/")
    assert ids(res) == [str(reel.pk)] and "audio" in res.json()["results"][0]
