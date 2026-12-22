"""Story replies as messages, hiding your story from people, and reporting stories."""

from datetime import timedelta

import pytest
from django.contrib.auth.models import Permission
from django.utils import timezone

from apps.messaging.models import Membership, Message
from apps.moderation.models import Report
from apps.notifications.models import Notification
from apps.social_graph.services import follow
from apps.stories.models import Story
from apps.stories.tasks import purge_expired_stories

pytestmark = pytest.mark.django_db
API = "/api/v1"


@pytest.fixture
def post_story(client_for, image_file):
    def _post(user, **extra):
        res = client_for(user).post(f"{API}/stories/", {"file": image_file(), **extra}, format="multipart")
        assert res.status_code == 201, res.content
        return res.json()

    return _post


def test_a_reply_arrives_as_a_message_linked_to_the_story(make_user, client_for, post_story):
    author, fan = make_user("author"), make_user("fan")
    follow(fan, author)
    follow(author, fan)  # so the chat isn't a request
    story = post_story(author)
    res = client_for(fan).post(f"{API}/stories/{story['id']}/reply/", {"body": "love this"}, format="json")
    assert res.status_code == 201, res.content
    sent = res.json()
    assert sent["kind"] == "story_reply" and sent["story"]["id"] == story["id"]
    conv_id = sent["conversation_id"]
    seen = client_for(author).get(f"{API}/conversations/{conv_id}/messages/").json()["results"][0]
    assert seen["body"] == "love this" and seen["story"]["is_available"] and seen["story"]["media_url"]

    Story.objects.filter(pk=story["id"]).update(expires_at=timezone.now() - timedelta(minutes=1))
    later = client_for(author).get(f"{API}/conversations/{conv_id}/messages/").json()["results"][0]
    assert later["story"] == {"id": None, "is_available": False, "media_type": None, "media_url": None, "author": None}


def test_replies_follow_messaging_rules_and_story_settings(make_user, client_for, post_story):
    author, stranger, me = make_user("author"), make_user("stranger"), make_user("me_user")
    story = post_story(author)  # public account: anyone can see it
    res = client_for(stranger).post(f"{API}/stories/{story['id']}/reply/", {"body": "hi"}, format="json")
    assert res.status_code == 201
    membership = Membership.objects.get(conversation_id=res.json()["conversation_id"], user=author)
    assert membership.status == Membership.Status.REQUEST  # they don't follow the stranger
    quiet = post_story(author, allow_replies=False)
    assert client_for(stranger).post(f"{API}/stories/{quiet['id']}/reply/", {"body": "hi"}).status_code == 403
    assert client_for(author).post(f"{API}/stories/{story['id']}/reply/", {"body": "me"}).status_code == 400
    assert client_for(me).post(f"{API}/stories/{story['id']}/reply/", {"body": ""}).status_code == 400


def test_unreacting_takes_the_notification_back(make_user, client_for, post_story):
    author, fan = make_user("author"), make_user("fan")
    story = post_story(author)
    c = client_for(fan)
    c.post(f"{API}/stories/{story['id']}/react/", {"emoji": "🔥"})
    assert Notification.objects.filter(verb=Notification.Verb.STORY_REACTION).exists()
    c.delete(f"{API}/stories/{story['id']}/react/")
    assert not Notification.objects.filter(verb=Notification.Verb.STORY_REACTION).exists()


def test_hiding_your_story_from_someone(make_user, client_for, post_story):
    author, nosy, friend = make_user("author"), make_user("nosy"), make_user("friend")
    for u in (nosy, friend):
        follow(u, author)
    story = post_story(author)
    a = client_for(author)
    a.post(f"{API}/highlights/", {"title": "Trip", "story_ids": [story["id"]]}, format="json")
    assert a.post(f"{API}/users/nosy/hide-story/").status_code == 204
    assert [e["user"]["username"] for e in a.get(f"{API}/me/story-hidden/").json()["results"]] == ["nosy"]
    hidden = {u: a.get(f"{API}/users/{u}/").json()["relationship"]["is_story_hidden"] for u in ("nosy", "friend")}
    assert hidden == {"nosy": True, "friend": False}
    n = client_for(nosy)
    assert n.get(f"{API}/users/author/").json()["relationship"]["is_story_hidden"] is False  # they aren't told
    assert n.get(f"{API}/stories/{story['id']}/").status_code == 404
    assert n.get(f"{API}/users/author/stories/").json()["results"] == []
    assert n.get(f"{API}/users/author/highlights/").json() == []
    assert n.post(f"{API}/stories/{story['id']}/reply/", {"body": "hi"}).status_code == 404
    assert client_for(friend).get(f"{API}/stories/{story['id']}/").status_code == 200
    assert len(client_for(friend).get(f"{API}/users/author/highlights/").json()) == 1
    assert a.post(f"{API}/users/author/hide-story/").status_code == 400  # not yourself
    a.delete(f"{API}/users/nosy/hide-story/")
    assert n.get(f"{API}/stories/{story['id']}/").status_code == 200


def test_reporting_a_story_keeps_it_until_decided_and_removal_hides_it(make_user, client_for, post_story):
    author, reporter, mod = make_user("author"), make_user("reporter"), make_user("mod_user")
    mod.user_permissions.add(Permission.objects.get(codename="review_report"))
    story = post_story(author, caption="bad caption")
    res = client_for(reporter).post(
        f"{API}/reports/", {"target_type": "story", "target_id": story["id"], "reason": "harassment"}, format="json"
    )
    assert res.status_code == 201, res.content
    report = Report.objects.get()
    assert report.reported_user == author and "bad caption" in report.content_snapshot

    Story.objects.filter(pk=story["id"]).update(expires_at=timezone.now() - timedelta(minutes=1))
    assert purge_expired_stories() == 0  # kept as evidence while the report is open
    Story.objects.filter(pk=story["id"]).update(expires_at=timezone.now() + timedelta(hours=1))

    item = client_for(mod).get(f"{API}/moderation/queue/").json()["results"][0]
    done = client_for(mod).post(
        f"{API}/moderation/queue/{item['id']}/resolve/", {"decision": "remove_content"}, format="json"
    )
    assert done.status_code == 200, done.content
    assert Story.objects.get(pk=story["id"]).removed_at is not None
    assert client_for(reporter).get(f"{API}/stories/{story['id']}/").status_code == 404
    assert not Message.objects.exists()
