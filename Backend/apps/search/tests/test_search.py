import pytest
from django.db import connection

from apps.communities.services import create_community
from apps.social_graph.services import block, follow

pytestmark = pytest.mark.django_db
API = "/api/v1"
postgres_only = pytest.mark.skipif(connection.vendor != "postgresql", reason="typo tolerance uses pg_trgm")


def ids(results):
    return [r["id"] for r in results]


def test_top_results_cover_people_hashtags_communities_and_posts(make_user, client_for, post_as):
    viewer, kevin = make_user("viewer"), make_user("kevin_otieno", display_name="Kevin Otieno")
    post_as(kevin, "Nairobi skyline at sunset #nairobi #travel")
    create_community(kevin, slug="nairobi-creators", name="Nairobi Creators")
    res = client_for(viewer).get(f"{API}/search/", {"q": "nairobi"})
    assert res.status_code == 200
    body = res.json()
    assert body["query"] == "nairobi"
    assert [h["name"] for h in body["hashtags"]] == ["nairobi"] and body["hashtags"][0]["post_count"] == 1
    assert [c["slug"] for c in body["communities"]] == ["nairobi-creators"]
    assert len(body["posts"]) == 1
    people = client_for(viewer).get(f"{API}/search/", {"q": "@kevin"}).json()["users"]
    assert [u["username"] for u in people] == ["kevin_otieno"]


def test_too_short_queries_return_nothing(make_user, client_for, post_as):
    viewer = make_user("viewer")
    post_as(make_user("ab"), "a b")
    body = client_for(viewer).get(f"{API}/search/", {"q": "a"}).json()
    assert body["users"] == body["hashtags"] == body["communities"] == body["posts"] == []


def test_search_respects_privacy_blocks_mutes_and_hides(make_user, client_for, post_as):
    viewer, follower = make_user("viewer"), make_user("follower")
    private, blocker, muted = make_user("secretive", is_private=True), make_user("blocker"), make_user("muted")
    hidden_author = make_user("hidden_author")
    post_as(private, "sunset from my balcony #secretspot")
    post_as(blocker, "sunset by the lake")
    post_as(muted, "sunset in Mombasa")
    hidden = post_as(hidden_author, "sunset over the savannah")
    public = post_as(make_user("open"), "sunset on the beach")
    block(blocker, viewer)
    client_for(viewer).post(f"{API}/users/muted/mute/")
    client_for(viewer).post(f"{API}/posts/{hidden.pk}/hide/")

    found = ids(client_for(viewer).get(f"{API}/search/posts/", {"q": "sunset"}).json()["results"])
    assert found == [str(public.pk)]
    # The private account's tag isn't revealed to anyone through counts or search.
    assert client_for(viewer).get(f"{API}/search/hashtags/", {"q": "secretspot"}).json()["results"] == []
    # Accounts that blocked you don't appear in people search either.
    assert client_for(viewer).get(f"{API}/search/users/", {"q": "blocker"}).json()["results"] == []
    # A follower of the private account can find its post.
    follow(follower, private)
    from apps.social_graph.services import accept_request

    accept_request(private, follower)
    assert len(client_for(follower).get(f"{API}/search/posts/", {"q": "balcony"}).json()["results"]) == 1


def test_hashtag_search_means_exactly_that_tag(make_user, client_for, post_as):
    viewer, a = make_user("viewer"), make_user("a_user")
    tagged = post_as(a, "Morning run #fitness", likes=5)
    post_as(a, "fitness is a mindset, no tag here")
    found = client_for(viewer).get(f"{API}/search/posts/", {"q": "#fitness"}).json()["results"]
    assert ids(found) == [str(tagged.pk)]


def test_removed_and_suspended_content_is_not_searchable(make_user, client_for, post_as):
    from django.utils import timezone

    from apps.posts.models import Post

    viewer, gone, removed_author = make_user("viewer"), make_user("gone"), make_user("removed_author")
    post_as(gone, "giraffe photo")
    removed = post_as(removed_author, "giraffe at dawn")
    Post.objects.filter(pk=removed.pk).update(removed_at=timezone.now())
    gone.is_active = False
    gone.save(update_fields=["is_active"])
    c = client_for(viewer)
    assert c.get(f"{API}/search/posts/", {"q": "giraffe"}).json()["results"] == []
    assert c.get(f"{API}/search/users/", {"q": "gone"}).json()["results"] == []


def test_results_paginate_without_counting(make_user, client_for, post_as):
    viewer, a = make_user("viewer"), make_user("poster")
    for i in range(5):
        post_as(a, f"Zebra crossing number {i}", photo=False)
    c = client_for(viewer)
    first = c.get(f"{API}/search/posts/", {"q": "zebra", "page_size": 2}).json()
    assert len(first["results"]) == 2 and first["previous"] is None and "page=2" in first["next"]
    second = c.get(first["next"]).json()
    third = c.get(second["next"]).json()
    assert len(third["results"]) == 1 and third["next"] is None
    assert len(set(ids(first["results"]) + ids(second["results"]) + ids(third["results"]))) == 5


def test_people_you_follow_rank_first(make_user, client_for):
    viewer = make_user("viewer")
    make_user("amani_a")
    followed = make_user("amani_b")
    follow(viewer, followed)
    found = client_for(viewer).get(f"{API}/search/users/", {"q": "amani"}).json()["results"]
    assert [u["username"] for u in found][0] == "amani_b"


def test_search_needs_sign_in(anon):
    assert anon.get(f"{API}/search/", {"q": "hello"}).status_code == 401


@postgres_only
def test_typos_still_find_people_and_posts(make_user, client_for, post_as):
    viewer = make_user("viewer")
    kiplagat = make_user("kiplagat_runs")
    post_as(kiplagat, "Training in Iten with the marathon squad")
    c = client_for(viewer)
    assert [u["username"] for u in c.get(f"{API}/search/users/", {"q": "kiplagt"}).json()["results"]] == [
        "kiplagat_runs"
    ]
    assert len(c.get(f"{API}/search/posts/", {"q": "marathn"}).json()["results"]) == 1
