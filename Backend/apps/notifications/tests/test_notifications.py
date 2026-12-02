import pytest

pytestmark = pytest.mark.django_db


def test_list_unread_and_mark_read(make_user, client_for, create_post):
    me, fan = make_user("me"), make_user("fan")
    post = create_post(me)
    client_for(fan).post("/api/v1/users/me/follow/")
    client_for(fan).post(f"/api/v1/posts/{post['id']}/like/")
    client = client_for(me)
    assert client.get("/api/v1/notifications/unread-count/").json() == {"unread": 2}
    items = client.get("/api/v1/notifications/").json()["results"]
    assert [n["verb"] for n in items] == ["like", "follow"]
    assert items[0]["actor"]["username"] == "fan"
    assert items[0]["post_id"] == post["id"]
    assert client.post(f"/api/v1/notifications/{items[0]['id']}/read/").status_code == 204
    assert client.get("/api/v1/notifications/unread-count/").json() == {"unread": 1}
    client.post("/api/v1/notifications/read-all/")
    assert client.get("/api/v1/notifications/unread-count/").json() == {"unread": 0}


def test_cannot_mark_someone_elses_notification(make_user, client_for):
    me, fan, other = make_user("me"), make_user("fan"), make_user("other")
    client_for(fan).post("/api/v1/users/me/follow/")
    nid = client_for(me).get("/api/v1/notifications/").json()["results"][0]["id"]
    assert client_for(other).post(f"/api/v1/notifications/{nid}/read/").status_code == 404


def test_no_self_notifications_and_preferences_respected(make_user, client_for, create_post):
    me, fan = make_user("me"), make_user("fan")
    post = create_post(me)
    client_for(me).post(f"/api/v1/posts/{post['id']}/like/")
    client_for(me).patch("/api/v1/me/settings/", {"notify_likes": False}, format="json")
    client_for(fan).post(f"/api/v1/posts/{post['id']}/like/")
    assert client_for(me).get("/api/v1/notifications/").json()["results"] == []
