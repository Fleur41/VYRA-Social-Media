import pytest
from django.db import connection
from django.test.utils import CaptureQueriesContext

from apps.social_graph.services import block, follow

pytestmark = pytest.mark.django_db
API = "/api/v1"


def test_liked_by_shows_people_you_follow_newest_first(make_user, client_for, create_post):
    me, author = make_user("me"), make_user("author")
    amani, zuri, kim, stranger, blocked = (
        make_user("amani"),
        make_user("zuri"),
        make_user("kim"),
        make_user("stranger"),
        make_user("blocked_one"),
    )
    for u in (author, amani, zuri, kim, blocked):
        follow(me, u)
    post = create_post(author, "sunset")
    for u in (stranger, amani, zuri, blocked, kim):
        client_for(u).post(f"{API}/posts/{post['id']}/like/")
    block(blocked, me)

    feed = client_for(me).get(f"{API}/feed/", {"order": "latest"}).json()["results"]
    item = next(p for p in feed if p["id"] == post["id"])
    assert [u["username"] for u in item["liked_by"]] == ["kim", "zuri"]  # newest first, 2 max, no blocks
    assert item["like_count"] == 5
    detail = client_for(stranger).get(f"{API}/posts/{post['id']}/").json()
    assert detail["liked_by"] == []  # follows nobody


def test_liked_by_costs_one_query_per_page(make_user, client_for, create_post):
    me = make_user("me")
    fans = [make_user(f"fan{i}") for i in range(3)]
    for f in fans:
        follow(me, f)

    def page_queries(n_posts):
        for i in range(n_posts):
            author = make_user(f"author{n_posts}_{i}")
            follow(me, author)
            post = create_post(author, f"post {i}")
            for f in fans:
                client_for(f).post(f"{API}/posts/{post['id']}/like/")
        c = client_for(me)
        with CaptureQueriesContext(connection) as ctx:
            res = c.get(f"{API}/feed/", {"order": "latest"})
        assert all(len(p["liked_by"]) == 2 for p in res.json()["results"])
        return len(ctx.captured_queries)

    assert page_queries(2) == page_queries(4)
