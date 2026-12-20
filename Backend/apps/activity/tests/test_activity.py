from datetime import timedelta

import pytest
from django.utils import timezone

from apps.activity.models import DailyUsage
from apps.activity.tasks import purge_daily_usage
from apps.insights.models import PostView
from apps.posts.models import Post, PostMedia

pytestmark = pytest.mark.django_db
API = "/api/v1"


def ids(res):
    return [r["id"] for r in res.json()["results"]]


def test_likes_list_and_bulk_unlike(make_user, client_for, create_post):
    me, author = make_user("me"), make_user("author")
    first, second = create_post(author, "one"), create_post(author, "two")
    c = client_for(me)
    c.post(f"{API}/posts/{second['id']}/like/")
    c.post(f"{API}/posts/{first['id']}/like/")
    assert ids(c.get(f"{API}/me/activity/likes/")) == [first["id"], second["id"]]  # most recent like first
    res = c.post(f"{API}/me/activity/likes/remove/", {"post_ids": [first["id"], second["id"]]}, format="json")
    assert res.json() == {"removed": 2}
    assert Post.objects.get(pk=first["id"]).like_count == 0
    assert c.get(f"{API}/me/activity/likes/").json()["results"] == []


def test_comments_list_and_bulk_delete_only_your_own(make_user, client_for, create_post):
    me, other = make_user("me"), make_user("other")
    post = create_post(other, "post")
    c = client_for(me)
    mine = c.post(f"{API}/posts/{post['id']}/comments/", {"body": "mine"}, format="json").json()
    theirs = client_for(other).post(f"{API}/posts/{post['id']}/comments/", {"body": "theirs"}, format="json").json()
    assert [x["body"] for x in c.get(f"{API}/me/activity/comments/").json()["results"]] == ["mine"]
    res = c.post(f"{API}/me/activity/comments/remove/", {"comment_ids": [mine["id"], theirs["id"]]}, format="json")
    assert res.json() == {"removed": 1}  # someone else's comment is untouched
    assert Post.objects.get(pk=post["id"]).comment_count == 1


def test_my_comments_say_which_post_they_are_on(make_user, client_for, create_post):
    me, author = make_user("me"), make_user("author")
    plain, pictured = create_post(author, "words"), create_post(author, "picture")
    PostMedia.objects.create(
        owner=author, post_id=pictured["id"], file="p/a.jpg", media_type="image", processing_status="ready"
    )
    c = client_for(me)
    for post in (plain, pictured):
        c.post(f"{API}/posts/{post['id']}/comments/", {"body": "hi"}, format="json")
    on_picture, on_words = c.get(f"{API}/me/activity/comments/").json()["results"]
    assert on_picture["post_id"] == pictured["id"] and on_picture["post_author"]["username"] == "author"
    assert "a.jpg" in on_picture["post_thumbnail_url"]
    assert on_words["post_thumbnail_url"] is None


def test_recently_viewed_can_be_cleared_without_changing_counts(make_user, client_for, create_post):
    me, author = make_user("me"), make_user("author")
    post = create_post(author, "seen")
    c = client_for(me)
    c.post(f"{API}/views/", {"post_ids": [post["id"]]}, format="json")
    assert ids(c.get(f"{API}/me/activity/viewed/")) == [post["id"]]
    assert c.delete(f"{API}/me/activity/viewed/").json() == {"removed": 1}
    assert not PostView.objects.filter(viewer=me).exists()
    assert Post.objects.get(pk=post["id"]).view_count == 1


def test_not_interested_list(make_user, client_for, create_post):
    me, author = make_user("me"), make_user("author")
    post = create_post(author, "meh")
    c = client_for(me)
    c.post(f"{API}/posts/{post['id']}/hide/")
    assert ids(c.get(f"{API}/me/activity/not-interested/")) == [post["id"]]
    c.delete(f"{API}/posts/{post['id']}/hide/")
    assert c.get(f"{API}/me/activity/not-interested/").json()["results"] == []


def test_time_spent_keeps_the_highest_total_and_shows_limits(make_user, client_for):
    me = make_user("me")
    c = client_for(me)
    today = timezone.localdate()
    c.post(f"{API}/me/activity/time/", {"date": str(today), "seconds": 1200}, format="json")
    res = c.post(f"{API}/me/activity/time/", {"date": str(today), "seconds": 900}, format="json")  # stale retry
    body = res.json()
    assert body["today_seconds"] == 1200 and len(body["days"]) == 7 and body["days"][-1]["seconds"] == 1200
    assert body["daily_average_seconds"] == 1200 // 7
    c.patch(f"{API}/me/settings/", {"daily_limit_minutes": 45, "break_reminder_minutes": 20}, format="json")
    body = c.get(f"{API}/me/activity/time/").json()
    assert body["daily_limit_minutes"] == 45 and body["break_reminder_minutes"] == 20
    old = c.post(f"{API}/me/activity/time/", {"date": str(today - timedelta(days=10)), "seconds": 5}, format="json")
    assert old.status_code == 400
    assert c.patch(f"{API}/me/settings/", {"daily_limit_minutes": 2}, format="json").status_code == 400


def test_time_spent_answers_for_the_devices_own_day(make_user, client_for):
    c = client_for(make_user("me"))
    tomorrow = timezone.localdate() + timedelta(days=1)  # already there, east of the server
    c.post(f"{API}/me/activity/time/", {"date": str(timezone.localdate()), "seconds": 600}, format="json")
    body = c.post(f"{API}/me/activity/time/", {"date": str(tomorrow), "seconds": 60}, format="json").json()
    assert body["today_seconds"] == 60 and body["total_seconds"] == 660
    assert body["days"][-1] == {"date": str(tomorrow), "seconds": 60}


def test_limits_can_be_turned_off(make_user, client_for):
    c = client_for(make_user("me"))
    c.patch(f"{API}/me/settings/", {"daily_limit_minutes": 45, "break_reminder_minutes": 20}, format="json")
    c.patch(f"{API}/me/settings/", {"daily_limit_minutes": None, "break_reminder_minutes": 20}, format="json")
    body = c.get(f"{API}/me/activity/time/").json()
    assert body["daily_limit_minutes"] is None and body["break_reminder_minutes"] == 20


def test_usage_totals_expire(make_user, settings):
    settings.USAGE_RETENTION_DAYS = 90
    me = make_user("me")
    DailyUsage.objects.create(user=me, date=timezone.localdate() - timedelta(days=91), seconds=60)
    DailyUsage.objects.create(user=me, date=timezone.localdate(), seconds=60)
    assert purge_daily_usage() == 1
