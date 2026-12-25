from datetime import timedelta

import jwt
import pytest
from django.test import override_settings
from django.utils import timezone

from apps.live import notifications, services
from apps.live.models import LiveComment, LiveReminder, LiveSession
from apps.live.providers.fake import FakeLiveProvider
from apps.notifications.models import Device
from apps.notifications.push.base import FakePushProvider

pytestmark = pytest.mark.django_db
API = "/api/v1"


@pytest.fixture(autouse=True)
def sent_events(monkeypatch):
    FakeLiveProvider.calls.clear()
    events = []
    monkeypatch.setattr("apps.live.events.send_to_users", lambda ids, kind, data: events.append((kind, ids, data)))
    return events


@pytest.fixture
def go_live(client_for):
    def _go(host, **fields):
        c = client_for(host)
        session = c.post(f"{API}/lives/", {"title": "Studio session", **fields}, format="json")
        assert session.status_code == 201, session.content
        res = c.post(f"{API}/lives/{session.json()['id']}/start/")
        assert res.status_code == 200, res.content
        return res.json()

    return _go


def test_go_live_join_and_end(make_user, client_for, go_live, sent_events, django_capture_on_commit_callbacks):
    host, fan = make_user("host"), make_user("fan")
    started = go_live(host)
    sid = started["session"]["id"]
    assert started["session"]["status"] == "live"
    assert started["credentials"]["token"].startswith("fake-publisher-")
    assert started["session"]["recording"]["recorded"] is False
    f = client_for(fan)
    assert [s["id"] for s in f.get(f"{API}/lives/").json()["results"]] == [sid]
    joined = f.post(f"{API}/lives/{sid}/join/").json()
    assert joined["credentials"]["token"].startswith("fake-viewer-")  # watch-only
    assert joined["session"]["viewer_count"] == 1
    f.post(f"{API}/lives/{sid}/join/")  # joining twice doesn't double count
    assert f.get(f"{API}/lives/{sid}/").json()["viewer_count"] == 1
    assert [v["user"]["username"] for v in client_for(host).get(f"{API}/lives/{sid}/viewers/").json()["results"]] == [
        "fan"
    ]
    assert f.get(f"{API}/lives/{sid}/viewers/").status_code == 403
    assert f.post(f"{API}/lives/{sid}/end/").status_code == 403
    sent_events.clear()
    with django_capture_on_commit_callbacks(execute=True):
        ended = client_for(host).post(f"{API}/lives/{sid}/end/").json()
    assert ended["status"] == "ended" and ended["end_reason"] == "host" and ended["peak_viewers"] == 1
    kind, recipients, data = sent_events[-1]
    assert kind == "live.updated" and fan.pk in recipients and data["status"] == "ended"
    assert ("end", LiveSession.objects.get().room_name) in FakeLiveProvider.calls
    assert f.post(f"{API}/lives/{sid}/join/").status_code == 409


def test_disabled_provider_is_honest_and_changes_nothing(make_user, client_for):
    host = make_user("host")
    c = client_for(host)
    sid = c.post(f"{API}/lives/", {"title": "Soon"}, format="json").json()["id"]
    with override_settings(LIVE_PROVIDER="disabled"):
        res = c.post(f"{API}/lives/{sid}/start/")
    assert res.status_code == 503 and res.json()["error"]["code"] == "live_unavailable"
    assert LiveSession.objects.get().status == "scheduled"


def test_one_live_at_a_time(make_user, client_for, go_live):
    host = make_user("host")
    go_live(host)
    c = client_for(host)
    second = c.post(f"{API}/lives/", {"title": "Another"}, format="json").json()
    assert c.post(f"{API}/lives/{second['id']}/start/").status_code == 409


def test_audiences(make_user, client_for, go_live):
    host, follower, stranger = make_user("host"), make_user("follower"), make_user("stranger")
    client_for(follower).post(f"{API}/users/host/follow/")
    sid = go_live(host, audience="followers")["session"]["id"]
    assert client_for(follower).get(f"{API}/lives/{sid}/").status_code == 200
    assert client_for(stranger).get(f"{API}/lives/{sid}/").status_code == 404
    assert client_for(stranger).post(f"{API}/lives/{sid}/join/").status_code == 404


def test_community_lives_are_for_members(make_user, client_for, go_live):
    host, member, outsider = make_user("host"), make_user("member"), make_user("outsider")
    client_for(host).post(f"{API}/communities/", {"slug": "jam-room", "name": "Jam"}, format="json")
    client_for(member).post(f"{API}/communities/jam-room/join/")
    c = client_for(outsider)
    assert c.post(f"{API}/lives/", {"title": "x", "audience": "community", "community": "jam-room"}).status_code == 403
    assert c.post(f"{API}/lives/", {"title": "x", "audience": "community"}).status_code == 400
    sid = go_live(host, audience="community", community="jam-room")["session"]["id"]
    assert client_for(member).post(f"{API}/lives/{sid}/join/").status_code == 200
    assert c.get(f"{API}/lives/{sid}/").status_code == 404
    assert [s["id"] for s in client_for(member).get(f"{API}/lives/?community=jam-room").json()["results"]] == [sid]


def test_chat_and_host_controls(make_user, client_for, go_live, sent_events, django_capture_on_commit_callbacks):
    host, fan, troll = make_user("host"), make_user("fan"), make_user("troll")
    sid = go_live(host)["session"]["id"]
    h, f, t = client_for(host), client_for(fan), client_for(troll)
    for c in (f, t):
        c.post(f"{API}/lives/{sid}/join/")
    sent_events.clear()
    hello = f.post(f"{API}/lives/{sid}/comments/", {"body": "hello!"}).json()
    kind, recipients, data = sent_events[-1]
    assert kind == "live.comment" and data["body"] == "hello!" and {host.pk, fan.pk, troll.pk} <= set(recipients)
    rude = t.post(f"{API}/lives/{sid}/comments/", {"body": "rude"}).json()
    assert f.delete(f"{API}/live-comments/{rude['id']}/").status_code == 403
    assert h.delete(f"{API}/live-comments/{rude['id']}/").status_code == 204
    assert [c["id"] for c in f.get(f"{API}/lives/{sid}/comments/").json()["results"]] == [hello["id"]]

    with django_capture_on_commit_callbacks(execute=True):
        assert h.post(f"{API}/lives/{sid}/viewers/troll/remove/").status_code == 204
    assert ("remove", LiveSession.objects.get().room_name, str(troll.pk)) in FakeLiveProvider.calls
    assert t.post(f"{API}/lives/{sid}/join/").status_code == 404  # can't rejoin
    assert t.get(f"{API}/lives/").json()["results"] == []
    assert h.get(f"{API}/lives/{sid}/").json()["viewer_count"] == 1

    h.patch(f"{API}/lives/{sid}/", {"chat_enabled": False}, format="json")
    assert f.post(f"{API}/lives/{sid}/comments/", {"body": "hi"}).status_code == 403


def test_cancel_scheduled_and_stale_cleanup(make_user, client_for, go_live):
    host = make_user("host")
    c = client_for(host)
    soon = c.post(f"{API}/lives/", {"title": "later"}, format="json").json()
    assert c.delete(f"{API}/lives/{soon['id']}/").status_code == 204
    sid = go_live(host)["session"]["id"]
    assert c.delete(f"{API}/lives/{sid}/").status_code == 409
    LiveSession.objects.filter(pk=sid).update(started_at=timezone.now() - timedelta(hours=5))
    forgotten = c.post(f"{API}/lives/", {"title": "forgotten"}, format="json").json()
    LiveSession.objects.filter(pk=forgotten["id"]).update(created_at=timezone.now() - timedelta(days=2))
    assert services.end_stale_sessions() == 2
    reasons = dict(LiveSession.objects.values_list("title", "end_reason"))
    assert reasons == {"Studio session": "timeout", "forgotten": "not_started"}


def test_planned_lives_are_listed_soonest_first(make_user, client_for):
    host, fan = make_user("host"), make_user("fan")
    c, now = client_for(host), timezone.now()

    def plan(title, when=None):
        return c.post(f"{API}/lives/", {"title": title, "scheduled_for": when}, format="json")

    def coming(client):
        return [s["title"] for s in client.get(f"{API}/lives/?status=scheduled").json()["results"]]

    assert plan("past", now - timedelta(minutes=1)).status_code == 400
    later = plan("later", now + timedelta(days=3)).json()
    soon = plan("soon", now + timedelta(days=2)).json()
    plan("being set up")
    assert coming(client_for(fan)) == coming(c) == ["soon", "later"]
    first = client_for(fan).get(f"{API}/lives/?status=scheduled&page_size=1").json()
    assert [s["title"] for s in client_for(fan).get(first["next"]).json()["results"]] == ["later"]

    url = f"{API}/lives/{later['id']}/"
    assert c.patch(url, {"scheduled_for": now - timedelta(days=1)}, format="json").status_code == 400
    assert c.patch(url, {"scheduled_for": None}, format="json").status_code == 400
    assert client_for(fan).patch(url, {"scheduled_for": now + timedelta(days=1)}, format="json").status_code == 403
    assert c.patch(url, {"scheduled_for": now + timedelta(days=1)}, format="json").status_code == 200
    assert coming(c) == ["later", "soon"]

    # The host didn't show up: only they still see it.
    LiveSession.objects.filter(pk=later["id"]).update(scheduled_for=now - timedelta(hours=2))
    assert coming(client_for(fan)) == ["soon"]
    assert coming(c) == ["later", "soon"]

    assert c.post(f"{API}/lives/{soon['id']}/start/").status_code == 200
    late = c.patch(f"{API}/lives/{soon['id']}/", {"scheduled_for": now + timedelta(days=1)}, format="json")
    assert late.status_code == 409


def test_a_planned_community_live_needs_its_host_in_the_community(make_user, client_for):
    owner, host = make_user("owner"), make_user("host")
    client_for(owner).post(f"{API}/communities/", {"name": "Makers", "slug": "makers"}, format="json")
    client_for(host).post(f"{API}/communities/makers/join/")
    body = {
        "title": "Q&A",
        "audience": "community",
        "community": "makers",
        "scheduled_for": timezone.now() + timedelta(days=1),
    }
    sid = client_for(host).post(f"{API}/lives/", body, format="json").json()["id"]
    coming = f"{API}/lives/?status=scheduled&community=makers"
    assert len(client_for(owner).get(coming).json()["results"]) == 1
    client_for(owner).post(f"{API}/communities/makers/members/host/remove/", {}, format="json")
    assert client_for(owner).get(coming).json()["results"] == []
    assert client_for(host).post(f"{API}/lives/{sid}/start/").status_code == 403
    assert LiveSession.objects.get(pk=sid).status == "scheduled"


def test_reminders_before_a_planned_live(make_user, client_for, django_capture_on_commit_callbacks):
    host, fan, quiet = make_user("host"), make_user("fan"), make_user("quiet")
    for user in (host, fan, quiet):
        Device.objects.create(user=user, token=user.username)
    fan.settings.notify_live = False
    fan.settings.save()
    h, f, now = client_for(host), client_for(fan), timezone.now()

    def pushes(run):
        FakePushProvider.outbox.clear()
        with django_capture_on_commit_callbacks(execute=True):
            run()
        return sorted((token, m.data["type"], m.data.get("actor")) for token, m in FakePushProvider.outbox)

    body = {"title": "Q&A", "scheduled_for": now + timedelta(hours=3)}
    url = f"{API}/lives/{h.post(f'{API}/lives/', body, format='json').json()['id']}/"
    assert h.post(f"{url}reminder/").status_code == 400
    assert f.post(f"{url}reminder/").json()["viewer_remind"] is True
    assert f.post(f"{url}reminder/").status_code == 200
    assert client_for(quiet).get(url).json()["viewer_remind"] is False
    assert pushes(notifications.remind) == []

    both = [("fan", "live_reminder", "host"), ("host", "live_reminder", None)]
    assert pushes(lambda: notifications.remind(now + timedelta(hours=2, minutes=50))) == both
    assert pushes(lambda: notifications.remind(now + timedelta(hours=2, minutes=51))) == []
    h.patch(url, {"title": "Q&A!"}, format="json")
    assert pushes(lambda: notifications.remind(now + timedelta(hours=2, minutes=52))) == []
    h.patch(url, {"scheduled_for": now + timedelta(hours=5)}, format="json")
    assert pushes(lambda: notifications.remind(now + timedelta(hours=4, minutes=50))) == both

    # Doesn't follow the host and has live notifications off, but asked for this one.
    assert pushes(lambda: h.post(f"{url}start/")) == [("fan", "live_started", "host")]
    assert f.post(f"{url}reminder/").status_code == 409
    h.post(f"{url}end/")
    assert not LiveReminder.objects.exists()


def test_who_is_not_reminded(make_user, client_for, django_capture_on_commit_callbacks):
    host, fan = make_user("host"), make_user("fan")
    h, f, now = client_for(host), client_for(fan), timezone.now()

    def plan(**when):
        body = {"title": "Q&A", "scheduled_for": now + timedelta(**when)}
        return f"{API}/lives/{h.post(f'{API}/lives/', body, format='json').json()['id']}/"

    # Set up, and asked for, minutes before: they know.
    f.post(f"{plan(minutes=10)}reminder/")
    assert notifications.remind() == 0

    url = plan(hours=3)
    f.post(f"{url}reminder/")
    soon = now + timedelta(hours=2, minutes=50)
    host.is_private = True
    host.save()
    session = LiveSession.objects.select_related("host").latest("created_at")
    assert notifications.reminder_ids(session) == []
    host.is_private = False
    host.save()
    session = LiveSession.objects.select_related("host").latest("created_at")
    assert notifications.reminder_ids(session) == [fan.pk]
    assert f.delete(f"{url}reminder/").json()["viewer_remind"] is False
    assert notifications.remind(soon) == 1  # the host


def test_chat_retention(make_user, client_for, go_live):
    host = make_user("host")
    sid = go_live(host)["session"]["id"]
    client_for(host).post(f"{API}/lives/{sid}/comments/", {"body": "welcome"})
    client_for(host).post(f"{API}/lives/{sid}/end/")
    assert services.purge_old_chat() == 0
    LiveSession.objects.filter(pk=sid).update(ended_at=timezone.now() - timedelta(days=31))
    assert services.purge_old_chat() == 1 and not LiveComment.objects.exists()


@override_settings(
    LIVE_PROVIDER="livekit", LIVEKIT_URL="wss://live.example.com", LIVEKIT_API_KEY="key", LIVEKIT_API_SECRET="s" * 32
)
def test_livekit_tokens_and_room_calls(make_user, client_for, monkeypatch, django_capture_on_commit_callbacks):
    posted = []

    class _Res:
        status_code = 200

    monkeypatch.setattr("apps.live.providers.livekit.httpx.post", lambda url, **kw: posted.append((url, kw)) or _Res())
    host, fan = make_user("host"), make_user("fan")
    c = client_for(host)
    sid = c.post(f"{API}/lives/", {"title": "Real"}, format="json").json()["id"]
    started = c.post(f"{API}/lives/{sid}/start/").json()
    claims = jwt.decode(started["credentials"]["token"], "s" * 32, algorithms=["HS256"])
    room = LiveSession.objects.get().room_name
    assert claims["iss"] == "key" and claims["sub"] == str(host.pk)
    assert claims["video"] == {
        "room": room,
        "roomJoin": True,
        "canSubscribe": True,
        "canPublish": True,
        "canPublishData": False,
    }
    viewer = client_for(fan).post(f"{API}/lives/{sid}/join/").json()["credentials"]
    assert jwt.decode(viewer["token"], "s" * 32, algorithms=["HS256"])["video"]["canPublish"] is False
    assert viewer["url"] == "wss://live.example.com"
    with django_capture_on_commit_callbacks(execute=True):
        c.post(f"{API}/lives/{sid}/end/")
    url, kw = posted[-1]
    assert url == "https://live.example.com/twirp/livekit.RoomService/DeleteRoom" and kw["json"] == {"room": room}
    admin_claims = jwt.decode(kw["headers"]["Authorization"].split()[1], "s" * 32, algorithms=["HS256"])
    assert admin_claims["video"] == {"roomCreate": True}  # what a real LiveKit server requires
