"""
N+1 guard for the busiest list endpoints: the number of queries a page costs
must not grow with the number of rows on it. Each endpoint is measured with
2 authors' worth of content, then again with 6.
"""

from datetime import timedelta

import pytest
from django.db import connection
from django.test.utils import CaptureQueriesContext
from django.utils import timezone

pytestmark = pytest.mark.django_db
API = "/api/v1"

ENDPOINTS = [
    "feed/?refresh=1",
    "feed/?order=latest",
    "users/viewer/posts/",
    "posts/{post}/comments/",
    "notifications/",
    "conversations/",
    "users/viewer/followers/",
    "users/viewer/following/",
    "communities/",
    "communities/hub/posts/",
    "opportunities/",
    "lives/?status=scheduled",
    "explore/?refresh=1",
    "explore/trending/?refresh=1",
    "search/posts/?q=tag",
    "search/users/?q=author",
    "search/communities/?q=club",
    "users/viewer/tagged/",
]


@pytest.fixture
def world(make_user, client_for, image_file):
    viewer = make_user("viewer")
    v = client_for(viewer)
    media = v.post(f"{API}/media/", {"file": image_file()}, format="multipart").json()
    post = v.post(f"{API}/posts/", {"caption": "mine", "media_ids": [media["id"]]}, format="json").json()
    v.post(f"{API}/communities/", {"slug": "hub", "name": "Hub"}, format="json")
    state = {"n": 0, "post": post["id"]}

    def add_authors(count):
        for _ in range(count):
            state["n"] += 1
            name = f"author{state['n']}"
            a = client_for(make_user(name))
            m = a.post(f"{API}/media/", {"file": image_file()}, format="multipart").json()
            a.post(
                f"{API}/posts/",
                {"caption": f"#tag {name} with @viewer", "media_ids": [m["id"]], "tags": [{"username": "viewer"}]},
                format="json",
            )
            v.post(f"{API}/users/{name}/follow/")
            a.post(f"{API}/users/viewer/follow/")
            a.post(f"{API}/posts/{post['id']}/like/")
            a.post(f"{API}/posts/{post['id']}/comments/", {"body": f"hi @viewer from {name}"})
            conv = a.post(f"{API}/conversations/direct/", {"username": "viewer"}).json()
            a.post(f"{API}/conversations/{conv['id']}/messages/", {"body": "hello"})
            a.post(f"{API}/communities/hub/join/")
            a.post(f"{API}/communities/hub/posts/", {"body": f"post by {name}"}, format="json")
            a.post(f"{API}/communities/", {"slug": f"club-{name}", "name": f"Club {name}"}, format="json")
            a.post(
                f"{API}/opportunities/",
                {"kind": "collaboration", "title": f"Collab with {name}", "description": "Let's make something."},
                format="json",
            )
            a.post(f"{API}/lives/", {"title": f"{name} live", "scheduled_for": timezone.now() + timedelta(days=1)})
            vm = v.post(f"{API}/media/", {"file": image_file()}, format="multipart").json()
            v.post(f"{API}/posts/", {"caption": f"for {name}", "media_ids": [vm["id"]]}, format="json")

    def queries(path):
        url = f"{API}/" + path.format(post=state["post"])
        with CaptureQueriesContext(connection) as ctx:
            res = v.get(url)
        assert res.status_code == 200, (url, res.content[:200])
        return len(ctx.captured_queries), len(res.json()["results"])

    state.update(add=add_authors, queries=queries)
    return state


def test_list_endpoints_have_no_n_plus_one(world):
    world["add"](2)
    small = {path: world["queries"](path) for path in ENDPOINTS}
    world["add"](4)
    problems = []
    for path in ENDPOINTS:
        count, rows = world["queries"](path)
        small_count, small_rows = small[path]
        assert rows > small_rows, f"{path}: fixture didn't add rows ({small_rows} -> {rows})"
        if count > small_count:
            problems.append(f"{path}: {small_count} queries for {small_rows} rows, {count} for {rows}")
    assert problems == []
