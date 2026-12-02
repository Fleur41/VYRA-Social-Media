import pytest
from django.utils import timezone

from apps.missions.models import MissionEnrollment
from apps.missions.tasks import send_mission_reminders
from apps.notifications.push.base import FakePushProvider
from apps.posts.models import Post

pytestmark = pytest.mark.django_db


def join(client, slug, **data):
    res = client.post(f"/api/v1/missions/{slug}/join/", data, format="json")
    assert res.status_code == 201, res.content
    return res.json()


def mine(client, enrollment_id):
    return client.get(f"/api/v1/me/missions/{enrollment_id}/").json()


def test_catalogue_is_seeded(make_user, client_for):
    client = client_for(make_user())
    slugs = [m["slug"] for m in client.get("/api/v1/missions/").json()]
    assert "first-reel-7-days" in slugs and len(slugs) == 5
    detail = client.get("/api/v1/missions/first-reel-7-days/").json()
    assert [s["kind"] for s in detail["steps"]] == ["manual", "create_story", "create_reel"]
    assert client.get("/api/v1/missions/?category=career").json()[0]["slug"] == "build-a-portfolio"


def test_suggestions_only_personalized_with_consent(make_user, client_for):
    client = client_for(make_user())
    client.patch("/api/v1/me/settings/", {"interests": ["languages", "travel"]}, format="json")
    data = client.get("/api/v1/missions/suggested/").json()
    assert data["personalized"] is False and all(r["matched_interests"] == [] for r in data["results"])
    client.patch("/api/v1/me/settings/", {"personalization_enabled": True}, format="json")
    data = client.get("/api/v1/missions/suggested/").json()
    assert data["personalized"] is True
    assert data["results"][0]["slug"] == "practice-a-language"
    assert data["results"][0]["matched_interests"] == ["languages", "travel"]


def test_reel_mission_progresses_from_real_activity(make_user, client_for, django_capture_on_commit_callbacks):
    user = make_user()
    client = client_for(user)
    enrollment = join(client, "first-reel-7-days")
    assert enrollment["percent_complete"] == 0 and enrollment["next_step"]["kind"] == "manual"
    manual, story, reel = (p["step"] for p in enrollment["progress"])

    # automatic steps can't be self-reported
    res = client.post(f"/api/v1/me/missions/{enrollment['id']}/steps/{reel['id']}/complete/")
    assert res.status_code == 400
    client.post(f"/api/v1/me/missions/{enrollment['id']}/steps/{manual['id']}/complete/")

    with django_capture_on_commit_callbacks(execute=True):
        Post.objects.create(author=user, kind=Post.Kind.REEL, caption="my first reel")
    data = mine(client, enrollment["id"])
    assert data["status"] == "active" and data["percent_complete"] == 67

    from apps.stories.models import Story

    with django_capture_on_commit_callbacks(execute=True):
        Story.objects.create(
            author=user,
            media="stories/x.jpg",
            media_type="image",
            expires_at=timezone.now() + timezone.timedelta(hours=24),
        )
    data = mine(client, enrollment["id"])
    assert data["status"] == "completed" and data["percent_complete"] == 100 and data["completed_at"]


def test_activity_before_joining_or_while_paused_does_not_count(
    make_user, client_for, django_capture_on_commit_callbacks
):
    user = make_user()
    client = client_for(user)
    with django_capture_on_commit_callbacks(execute=True):
        Post.objects.create(author=user, caption="old post")
    enrollment = join(client, "learn-basic-editing")
    assert mine(client, enrollment["id"])["percent_complete"] == 0
    client.post(f"/api/v1/me/missions/{enrollment['id']}/pause/")
    with django_capture_on_commit_callbacks(execute=True):
        Post.objects.create(author=user, caption="while paused")
    assert all(p["count"] == 0 for p in mine(client, enrollment["id"])["progress"])
    client.post(f"/api/v1/me/missions/{enrollment['id']}/resume/")
    with django_capture_on_commit_callbacks(execute=True):
        Post.objects.create(author=user, caption="1")
        Post.objects.create(author=user, caption="2")
    publish = next(p for p in mine(client, enrollment["id"])["progress"] if p["step"]["kind"] == "create_post")
    assert publish["count"] == 2 and publish["completed_at"]


def test_follow_and_message_steps(make_user, client_for, django_capture_on_commit_callbacks):
    user = make_user("me")
    for name in ("a", "b", "c"):
        make_user(name)
    client = client_for(user)
    enrollment = join(client, "practice-a-language")
    with django_capture_on_commit_callbacks(execute=True):
        for name in ("a", "b", "c"):
            client.post(f"/api/v1/users/{name}/follow/")
        conv = client.post("/api/v1/conversations/direct/", {"username": "a"}).json()
        client.post(f"/api/v1/conversations/{conv['id']}/messages/", {"body": "Hola!"})
    kinds = {p["step"]["kind"]: p for p in mine(client, enrollment["id"])["progress"]}
    assert kinds["follow_accounts"]["completed_at"] and kinds["follow_accounts"]["count"] == 3
    assert kinds["start_conversation"]["completed_at"]


def test_join_twice_cancel_and_rejoin(make_user, client_for):
    client = client_for(make_user())
    first = join(client, "find-collaborators")
    assert client.post("/api/v1/missions/find-collaborators/join/").status_code == 409
    assert client.post(f"/api/v1/me/missions/{first['id']}/cancel/").json()["status"] == "cancelled"
    assert client.post(f"/api/v1/me/missions/{first['id']}/resume/").status_code == 409
    join(client, "find-collaborators")
    assert len(client.get("/api/v1/me/missions/").json()["results"]) == 2
    assert len(client.get("/api/v1/me/missions/?status=active").json()["results"]) == 1


def test_enrollments_are_private(make_user, client_for):
    owner, other = make_user("owner"), make_user("other")
    enrollment = join(client_for(owner), "build-a-portfolio")
    assert client_for(other).get(f"/api/v1/me/missions/{enrollment['id']}/").status_code == 404
    assert client_for(other).post(f"/api/v1/me/missions/{enrollment['id']}/pause/").status_code == 404


def test_opt_in_reminders(make_user, client_for):
    FakePushProvider.outbox.clear()
    a, b = make_user("a"), make_user("b")
    for u in (a, b):
        client_for(u).post("/api/v1/devices/", {"token": f"tok-{u.username}"})
    hour = timezone.now().hour
    join(client_for(a), "first-reel-7-days", reminders_enabled=True, reminder_hour_utc=hour)
    join(client_for(b), "first-reel-7-days")  # reminders off by default
    assert send_mission_reminders() == 1
    assert send_mission_reminders() == 0  # once a day
    token, msg = FakePushProvider.outbox[0]
    assert token == "tok-a" and msg.body.startswith("Next step:")
    assert MissionEnrollment.objects.get(user=a).last_reminded_on == timezone.now().date()
