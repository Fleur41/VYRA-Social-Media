"""Notifications added in Phase 8 step 4: stories, communities, live, opportunities, missions."""

import pytest

from apps.live.providers.fake import FakeLiveProvider
from apps.missions.models import MissionStep, MissionTemplate, PointsEntry
from apps.notifications.models import Notification
from apps.social_graph.services import block, follow, mute

pytestmark = pytest.mark.django_db
API = "/api/v1"
V = Notification.Verb


@pytest.fixture(autouse=True)
def _quiet_live(monkeypatch):
    FakeLiveProvider.calls.clear()
    monkeypatch.setattr("apps.live.events.send_to_users", lambda ids, kind, data: None)


def feed(client):
    return client.get(f"{API}/notifications/").json()["results"]


def verbs(user):
    return sorted(Notification.objects.filter(recipient=user).values_list("verb", flat=True))


def test_story_reactions_notify_once(make_user, client_for, image_file):
    author, fan = make_user("author"), make_user("fan")
    follow(fan, author)
    story = client_for(author).post(f"{API}/stories/", {"file": image_file()}, format="multipart").json()
    c = client_for(fan)
    c.post(f"{API}/stories/{story['id']}/react/", {"emoji": "🔥"})
    c.post(f"{API}/stories/{story['id']}/react/", {"emoji": "😍"})  # changing the emoji
    rows = [n for n in feed(client_for(author)) if n["verb"] != "follow"]
    assert [(n["verb"], n["story_id"], n["actor"]["username"]) for n in rows] == [
        ("story_reaction", story["id"], "fan")
    ]


def test_join_requests_go_to_moderators_and_approval_comes_from_vyra(make_user, client_for):
    owner, mod, member, asker = make_user("owner"), make_user("mod_user"), make_user("member"), make_user("asker")
    o = client_for(owner)
    o.post(
        f"{API}/communities/",
        {"slug": "secret-garden", "name": "Secret Garden", "visibility": "private"},
        format="json",
    )
    for u in (mod, member):
        client_for(u).post(f"{API}/communities/secret-garden/join/")
        o.post(f"{API}/communities/secret-garden/requests/{u.username}/approve/")
    o.post(f"{API}/communities/secret-garden/members/mod_user/role/", {"role": "moderator"}, format="json")
    Notification.objects.all().delete()

    client_for(asker).post(f"{API}/communities/secret-garden/join/")
    assert verbs(owner) == ["community_join_request"] and verbs(mod) == ["community_join_request"]
    assert verbs(member) == []
    assert client_for(mod).post(f"{API}/communities/secret-garden/requests/asker/approve/").status_code == 204
    assert verbs(owner) == [] and verbs(mod) == []  # handled, so it's gone for every moderator
    approved = feed(client_for(asker))[0]
    assert approved["verb"] == "community_join_approved" and approved["actor"] is None
    assert approved["community_slug"] == "secret-garden" and approved["community_name"] == "Secret Garden"


def test_cancelled_request_and_community_comments(make_user, client_for):
    owner, asker, member = make_user("owner"), make_user("asker"), make_user("member")
    o = client_for(owner)
    o.post(
        f"{API}/communities/",
        {"slug": "secret-garden", "name": "Secret Garden", "visibility": "private"},
        format="json",
    )
    client_for(asker).post(f"{API}/communities/secret-garden/join/")
    client_for(asker).post(f"{API}/communities/secret-garden/leave/")
    assert verbs(owner) == []
    client_for(member).post(f"{API}/communities/secret-garden/join/")
    o.post(f"{API}/communities/secret-garden/requests/member/approve/")
    post = o.post(f"{API}/communities/secret-garden/posts/", {"body": "hello"}, format="json").json()
    client_for(member).post(f"{API}/community-posts/{post['id']}/comments/", {"body": "hi!"}, format="json")
    o.post(f"{API}/community-posts/{post['id']}/comments/", {"body": "my own"}, format="json")
    rows = [n for n in feed(o) if n["verb"] == "community_comment"]
    assert len(rows) == 1 and rows[0]["community_post_id"] == post["id"]


def test_going_live_tells_followers_who_can_watch(make_user, client_for, django_capture_on_commit_callbacks):
    host = make_user("host")
    fan, muter, blocked, off, stranger = (make_user(n) for n in ("fan", "muter", "blocked_fan", "off", "stranger"))
    for u in (fan, muter, blocked, off):
        follow(u, host)
    mute(muter, host)
    block(host, blocked)
    off.settings.notify_live = False
    off.settings.save()
    h = client_for(host)
    sid = h.post(f"{API}/lives/", {"title": "Studio"}, format="json").json()["id"]
    with django_capture_on_commit_callbacks(execute=True):
        assert h.post(f"{API}/lives/{sid}/start/").status_code == 200
    got = set(Notification.objects.filter(verb=V.LIVE_STARTED).values_list("recipient__username", flat=True))
    assert got == {"fan"}
    assert feed(client_for(fan))[0]["live_session_id"] == sid
    with django_capture_on_commit_callbacks(execute=True):
        h.post(f"{API}/lives/{sid}/end/")
    assert not Notification.objects.filter(verb=V.LIVE_STARTED).exists()  # ended lives aren't announced


def test_interest_in_a_listing_notifies_the_organizer(make_user, client_for):
    organizer, fan = make_user("organizer"), make_user("fan")
    data = {
        "kind": "collaboration",
        "title": "Looking for a beat maker",
        "description": "Making an EP, want a producer to collaborate.",
        "topics": ["music"],
    }
    opp = client_for(organizer).post(f"{API}/opportunities/", data, format="json").json()
    f = client_for(fan)
    f.post(f"{API}/opportunities/{opp['id']}/respond/", {"message": "private note"})
    row = feed(client_for(organizer))[0]
    assert row["verb"] == "opportunity_response" and row["opportunity_id"] == opp["id"]
    assert "private note" not in str(row)
    f.delete(f"{API}/opportunities/{opp['id']}/respond/")
    assert verbs(organizer) == []


@pytest.fixture
def quick_mission():
    template = MissionTemplate.objects.create(
        slug="quick-win", title="Quick win", summary="s", goal="g", category="create", reward_points=50
    )
    step = MissionStep.objects.create(template=template, position=1, title="Do it")
    return template, step


def test_completing_a_mission_pays_points_once_and_notifies(make_user, client_for, quick_mission):
    _, step = quick_mission
    me = make_user("me_user")
    c = client_for(me)
    first = c.post(f"{API}/missions/quick-win/join/", {}, format="json").json()
    done = c.post(f"{API}/me/missions/{first['id']}/steps/{step.pk}/complete/").json()
    assert done["status"] == "completed"
    body = c.get(f"{API}/me/points/").json()
    assert body["total"] == 50 and body["recent"][0]["mission_slug"] == "quick-win"
    note = feed(c)[0]
    assert note["verb"] == "mission_completed" and note["actor"] is None and note["mission_title"] == "Quick win"

    again = c.post(f"{API}/missions/quick-win/join/", {}, format="json").json()  # rejoin after completing
    c.post(f"{API}/me/missions/{again['id']}/steps/{step.pk}/complete/")
    assert c.get(f"{API}/me/points/").json()["total"] == 50  # no farming
    assert PointsEntry.objects.filter(user=me).count() == 1


def test_new_notification_settings_can_be_turned_off(make_user, client_for, quick_mission):
    _, step = quick_mission
    me = make_user("me_user")
    c = client_for(me)
    c.patch(f"{API}/me/settings/", {"notify_missions": False}, format="json")
    enrollment = c.post(f"{API}/missions/quick-win/join/", {}, format="json").json()
    c.post(f"{API}/me/missions/{enrollment['id']}/steps/{step.pk}/complete/")
    assert verbs(me) == []
    assert c.get(f"{API}/me/points/").json()["total"] == 50  # points still count
