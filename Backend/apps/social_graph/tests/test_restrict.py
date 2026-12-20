import pytest

from apps.messaging.models import Membership
from apps.notifications.models import Notification
from apps.posts.models import Post
from apps.social_graph.services import follow

pytestmark = pytest.mark.django_db
API = "/api/v1"


def comments(client, post_id):
    return [c["body"] for c in client.get(f"{API}/posts/{post_id}/comments/").json()["results"]]


def test_restricting_is_silent_and_listed_only_for_you(make_user, client_for):
    me, pest = make_user("me_user"), make_user("pest")
    c = client_for(me)
    assert c.post(f"{API}/users/pest/restrict/").status_code == 204
    assert [e["user"]["username"] for e in c.get(f"{API}/me/restricted/").json()["results"]] == ["pest"]
    assert client_for(pest).get(f"{API}/me/restricted/").json()["results"] == []
    assert not Notification.objects.filter(recipient=pest).exists()
    assert c.post(f"{API}/users/me_user/restrict/").status_code == 400  # not yourself
    assert c.delete(f"{API}/users/pest/restrict/").status_code == 204
    assert c.get(f"{API}/me/restricted/").json()["results"] == []


def test_restricted_comments_are_seen_only_by_them_and_you_until_approved(make_user, client_for, create_post):
    me, pest, other = make_user("me_user"), make_user("pest"), make_user("other")
    post = create_post(me, "my post")
    client_for(me).post(f"{API}/users/pest/restrict/")
    p = client_for(pest)
    res = p.post(f"{API}/posts/{post['id']}/comments/", {"body": "rude comment @other"}, format="json")
    assert res.status_code == 201 and res.json()["needs_approval"] is False  # they're not told
    comment_id = res.json()["id"]
    client_for(other).post(f"{API}/posts/{post['id']}/comments/", {"body": "nice"}, format="json")

    assert comments(p, post["id"]) == ["rude comment @other", "nice"]  # looks normal to them
    assert comments(client_for(other), post["id"]) == ["nice"]
    mine = client_for(me).get(f"{API}/posts/{post['id']}/comments/").json()["results"]
    assert [(c["body"], c["needs_approval"]) for c in mine] == [("rude comment @other", True), ("nice", False)]
    assert Post.objects.get(pk=post["id"]).comment_count == 1
    assert not Notification.objects.filter(recipient=me, actor=pest).exists()
    assert not Notification.objects.filter(recipient=other, actor=pest).exists()  # no mention either

    assert client_for(other).post(f"{API}/comments/{comment_id}/approve/").status_code == 404
    assert client_for(me).post(f"{API}/comments/{comment_id}/approve/").status_code == 200
    assert comments(client_for(other), post["id"]) == ["rude comment @other", "nice"]
    assert Post.objects.get(pk=post["id"]).comment_count == 2


def test_deleting_restricted_comments_keeps_counts_right(make_user, client_for, create_post):
    me, pest = make_user("me_user"), make_user("pest")
    post = create_post(me, "my post")
    client_for(me).post(f"{API}/users/pest/restrict/")
    cid = client_for(pest).post(f"{API}/posts/{post['id']}/comments/", {"body": "x"}, format="json").json()["id"]
    assert client_for(me).delete(f"{API}/comments/{cid}/").status_code == 204
    assert Post.objects.get(pk=post["id"]).comment_count == 0


def test_restricted_messages_go_to_requests_and_receipts_hide(make_user, client_for):
    me, pest = make_user("me_user"), make_user("pest")
    follow(me, pest)
    p = client_for(pest)
    conv = p.post(f"{API}/conversations/direct/", {"username": "me_user"}).json()
    p.post(f"{API}/conversations/{conv['id']}/messages/", {"body": "hi"}, format="json")
    assert Membership.objects.get(conversation_id=conv["id"], user=me).status == Membership.Status.ACTIVE
    client_for(me).get(f"{API}/conversations/{conv['id']}/messages/")  # I read it
    client_for(me).post(f"{API}/users/pest/restrict/")
    assert Membership.objects.get(conversation_id=conv["id"], user=me).status == Membership.Status.REQUEST
    members = p.get(f"{API}/conversations/{conv['id']}/").json()["members"]
    mine = next(m for m in members if m["user"]["username"] == "me_user")
    assert mine["last_read_at"] is None  # they can't tell whether I've read it


def test_new_chat_from_restricted_follower_is_a_request(make_user, client_for):
    me, pest = make_user("me_user"), make_user("pest")
    follow(me, pest)
    client_for(me).post(f"{API}/users/pest/restrict/")
    conv = client_for(pest).post(f"{API}/conversations/direct/", {"username": "me_user"}).json()
    client_for(pest).post(f"{API}/conversations/{conv['id']}/messages/", {"body": "hi"}, format="json")
    assert Membership.objects.get(conversation_id=conv["id"], user=me).status == Membership.Status.REQUEST


def test_restricted_people_cannot_mention_or_tag_you(make_user, client_for, create_post):
    me, pest = make_user("me_user"), make_user("pest")
    client_for(me).post(f"{API}/users/pest/restrict/")
    res = client_for(pest).post(
        f"{API}/posts/", {"caption": "hey @me_user", "tags": [{"username": "me_user"}]}, format="json"
    )
    assert res.status_code == 400
    ok = create_post(pest, "hey @me_user")
    assert ok["mentions"] == [] and not Notification.objects.filter(recipient=me).exists()


def test_profile_says_whether_you_restricted_them_only_to_you(make_user, client_for):
    me, pest = make_user("me_user"), make_user("pest")
    client_for(me).post(f"{API}/users/pest/restrict/")
    assert client_for(me).get(f"{API}/users/pest/").json()["relationship"]["is_restricted"] is True
    assert client_for(pest).get(f"{API}/users/me_user/").json()["relationship"]["is_restricted"] is False


def test_hidden_replies_can_be_found_by_them_and_you(make_user, client_for, create_post):
    me, pest, other = make_user("me_user"), make_user("pest"), make_user("other")
    post = create_post(me, "my post")
    url = f"{API}/posts/{post['id']}/comments/"
    top = client_for(other).post(url, {"body": "nice"}, format="json").json()
    client_for(me).post(f"{API}/users/pest/restrict/")
    reply = client_for(pest).post(url, {"body": "rude", "parent_id": top["id"]}, format="json").json()

    def counts(user):
        comment = client_for(user).get(url).json()["results"][0]
        return comment["reply_count"], comment["pending_reply_count"]

    assert counts(me) == (0, 1)
    assert counts(pest) == (1, 0)  # nothing tells them
    assert counts(other) == (0, 0)
    client_for(me).post(f"{API}/comments/{reply['id']}/approve/")
    assert counts(me) == counts(pest) == counts(other) == (1, 0)
