import pytest

from apps.interactions.models import Comment
from apps.notifications.models import Notification
from apps.posts.models import Post

pytestmark = pytest.mark.django_db


def test_like_is_idempotent_and_counts(make_user, client_for, create_post):
    author, fan = make_user("author"), make_user("fan")
    post = create_post(author)
    url = f"/api/v1/posts/{post['id']}/like/"
    client = client_for(fan)
    assert client.post(url).json() == {"liked": True, "like_count": 1}
    assert client.post(url).json() == {"liked": True, "like_count": 1}
    assert client.get(f"/api/v1/posts/{post['id']}/").json()["viewer_has_liked"] is True
    assert Notification.objects.filter(recipient=author, verb="like").count() == 1
    likers = client_for(author).get(f"/api/v1/posts/{post['id']}/likes/").json()["results"]
    assert [x["user"]["username"] for x in likers] == ["fan"]
    assert client.delete(url).json() == {"liked": False, "like_count": 0}
    assert client.delete(url).json() == {"liked": False, "like_count": 0}
    assert not Notification.objects.filter(verb="like").exists()


def test_cannot_interact_with_invisible_post(make_user, client_for, create_post):
    author, outsider = make_user("author", is_private=True), make_user("outsider")
    post = create_post(author)
    client = client_for(outsider)
    assert client.post(f"/api/v1/posts/{post['id']}/like/").status_code == 404
    assert client.post(f"/api/v1/posts/{post['id']}/comments/", {"body": "hi"}).status_code == 404
    assert client.get(f"/api/v1/posts/{post['id']}/comments/").status_code == 404
    assert client.post(f"/api/v1/posts/{post['id']}/save/").status_code == 404


def test_comments_and_replies(make_user, client_for, create_post):
    author, a, b = make_user("author"), make_user("a"), make_user("b")
    post = create_post(author)
    url = f"/api/v1/posts/{post['id']}/comments/"
    top = client_for(a).post(url, {"body": "Love this!"}).json()
    reply = client_for(b).post(url, {"body": "Same", "parent_id": top["id"]}).json()
    # reply to a reply is flattened onto the top-level comment
    nested = client_for(author).post(url, {"body": "Thanks", "parent_id": reply["id"]}).json()
    assert nested["parent_id"] == top["id"]

    listed = client_for(a).get(url).json()["results"]
    assert [c["id"] for c in listed] == [top["id"]]
    assert listed[0]["reply_count"] == 2
    replies = client_for(a).get(f"/api/v1/comments/{top['id']}/replies/").json()["results"]
    assert [c["id"] for c in replies] == [reply["id"], nested["id"]]
    assert Post.objects.get(pk=post["id"]).comment_count == 3
    assert Notification.objects.filter(recipient=a, verb="reply").count() == 2
    assert Notification.objects.filter(recipient=author, verb="comment").count() == 2


def test_comment_edit_and_delete_permissions(make_user, client_for, create_post):
    author, commenter, other = make_user("author"), make_user("commenter"), make_user("other")
    post = create_post(author)
    c = client_for(commenter).post(f"/api/v1/posts/{post['id']}/comments/", {"body": "first"}).json()
    client_for(other).post(f"/api/v1/posts/{post['id']}/comments/", {"body": "r", "parent_id": c["id"]})
    url = f"/api/v1/comments/{c['id']}/"
    assert client_for(other).patch(url, {"body": "x"}).status_code == 403
    assert client_for(author).patch(url, {"body": "x"}).status_code == 403  # post author can delete, not edit
    assert client_for(commenter).patch(url, {"body": "edited"}).json()["edited_at"] is not None
    assert client_for(other).delete(url).status_code == 403
    assert client_for(author).delete(url).status_code == 204  # post author moderates their post
    assert not Comment.objects.exists()
    assert Post.objects.get(pk=post["id"]).comment_count == 0


def test_comments_disabled(make_user, client_for, create_post):
    author = make_user("author")
    post = create_post(author, comments_enabled=False)
    res = client_for(make_user()).post(f"/api/v1/posts/{post['id']}/comments/", {"body": "hi"})
    assert res.status_code == 403


def test_blocked_users_comments_are_hidden(make_user, client_for, create_post):
    author, viewer, troll = make_user("author"), make_user("viewer"), make_user("troll")
    post = create_post(author)
    client_for(troll).post(f"/api/v1/posts/{post['id']}/comments/", {"body": "troll"})
    client_for(viewer).post("/api/v1/users/troll/block/")
    assert client_for(viewer).get(f"/api/v1/posts/{post['id']}/comments/").json()["results"] == []


def test_saved_posts(make_user, client_for, create_post):
    author, me = make_user("author"), make_user("me")
    p1, p2 = create_post(author, "one"), create_post(author, "two")
    client = client_for(me)
    client.post(f"/api/v1/posts/{p2['id']}/save/")
    client.post(f"/api/v1/posts/{p1['id']}/save/")
    saved = client.get("/api/v1/me/saved/").json()["results"]
    assert [p["id"] for p in saved] == [p1["id"], p2["id"]]  # most recently saved first
    assert saved[0]["viewer_has_saved"] is True
    client.delete(f"/api/v1/posts/{p1['id']}/save/")
    assert [p["id"] for p in client.get("/api/v1/me/saved/").json()["results"]] == [p2["id"]]
    # saved posts that become private disappear from the list
    client_for(author).patch("/api/v1/me/", {"is_private": True}, format="json")
    assert client.get("/api/v1/me/saved/").json()["results"] == []
