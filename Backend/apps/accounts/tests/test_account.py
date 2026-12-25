import io

import pytest
from django.contrib.auth import get_user_model
from PIL import Image

from apps.posts.models import Post
from apps.social_graph.models import Follow

pytestmark = pytest.mark.django_db
User = get_user_model()


def test_me_get_and_patch(make_user, client_for):
    user = make_user("simon")
    client = client_for(user)
    res = client.patch("/api/v1/me/", {"display_name": "Simon Muriithi", "bio": "Android dev", "username": "simon_m"})
    assert res.status_code == 200
    assert res.json()["username"] == "simon_m"
    assert res.json()["bio"] == "Android dev"
    # read-only fields are ignored
    client.patch("/api/v1/me/", {"is_verified": True, "email": "x@example.com"})
    user.refresh_from_db()
    assert user.is_verified is False
    assert user.email == "simon@example.com"


def test_username_taken(make_user, client_for):
    make_user("taken")
    client = client_for(make_user("simon"))
    for name in ("taken", "TAKEN"):
        res = client.patch("/api/v1/me/", {"username": name})
        assert res.status_code == 400
        assert "This username is taken." in str(res.json())
    res = client.patch("/api/v1/me/", {"username": "x" * 31})
    assert res.status_code == 400


def test_switching_to_public_approves_pending_requests(make_user, client_for):
    owner = make_user("owner", is_private=True)
    fan = make_user("fan")
    client_for(fan).post("/api/v1/users/owner/follow/")
    assert Follow.objects.get(follower=fan).status == "pending"
    client_for(owner).patch("/api/v1/me/", {"is_private": False})
    assert Follow.objects.get(follower=fan).status == "accepted"


def test_settings_get_and_patch(make_user, client_for):
    client = client_for(make_user())
    res = client.get("/api/v1/me/settings/")
    assert res.status_code == 200
    assert res.json()["theme"] == "dark"
    res = client.patch(
        "/api/v1/me/settings/",
        {"theme": "light", "app_language": "sw", "translation_target_language": "fr", "interests": ["tech", "music"]},
    )
    assert res.status_code == 200
    assert res.json()["app_language"] == "sw"
    assert client.patch("/api/v1/me/settings/", {"app_language": "xx"}).status_code == 400


def test_avatar_upload_strips_exif(make_user, client_for, image_file):
    user = make_user()
    res = client_for(user).put("/api/v1/me/avatar/", {"avatar": image_file(exif_gps=True)}, format="multipart")
    assert res.status_code == 200, res.content
    assert res.json()["avatar_url"]
    user.refresh_from_db()
    with Image.open(io.BytesIO(user.avatar.read())) as img:
        assert not img.getexif()


def test_avatar_rejects_non_image(make_user, client_for):
    from django.core.files.uploadedfile import SimpleUploadedFile

    bogus = SimpleUploadedFile("evil.jpg", b"not an image at all", content_type="image/jpeg")
    res = client_for(make_user()).put("/api/v1/me/avatar/", {"avatar": bogus}, format="multipart")
    assert res.status_code == 400


def test_account_deletion_requires_password_and_cascades(make_user, client_for, create_post):
    user = make_user("leaving")
    other = make_user("other")
    create_post(user)
    client_for(other).post("/api/v1/users/leaving/follow/")
    client = client_for(user)
    assert client.post("/api/v1/me/delete/", {"password": "wrong"}).status_code == 400
    assert client.post("/api/v1/me/delete/", {"password": "Str0ng-pass-123"}).status_code == 204
    assert not User.objects.filter(username="leaving").exists()
    assert Post.objects.count() == 0
    assert Follow.objects.count() == 0
    assert client.get("/api/v1/me/").status_code == 401


def test_profile_view_counts_and_relationship(make_user, client_for, create_post):
    kevin = make_user("kevin")
    viewer = make_user("viewer")
    create_post(kevin)
    client_for(viewer).post("/api/v1/users/kevin/follow/")
    res = client_for(viewer).get("/api/v1/users/kevin/")
    assert res.status_code == 200
    body = res.json()
    assert body["posts_count"] == 1
    assert body["followers_count"] == 1
    assert body["relationship"]["follow_status"] == "following"
    assert body["can_view_content"] is True
    assert client_for(kevin).get("/api/v1/users/kevin/").json()["relationship"] is None


def test_user_search_excludes_blocked(make_user, client_for):
    me = make_user("me")
    make_user("diana_w", display_name="Diana Wanjiku")
    blocker = make_user("diana_x")
    client_for(blocker).post("/api/v1/users/me/block/")
    res = client_for(me).get("/api/v1/users/", {"search": "diana"})
    assert [u["username"] for u in res.json()["results"]] == ["diana_w"]


def test_security_events_listed(make_user, client_for):
    user = make_user()
    res = client_for(user).get("/api/v1/me/security-events/")
    assert res.status_code == 200
    assert res.json()["results"][0]["event_type"] == "register"


def test_security_events_name_the_device(make_user, anon, client_for):
    user, other = make_user("amina"), make_user("other")
    phone = {"HTTP_X_DEVICE_NAME": "Pixel 8", "HTTP_X_PLATFORM": "Android"}
    anon.post("/api/v1/auth/login/", {"login": "amina", "password": "wrong"}, **phone)
    odd = {"HTTP_X_DEVICE_NAME": "x" * 200, "HTTP_X_PLATFORM": "toaster"}
    anon.post("/api/v1/auth/login/", {"login": "amina", "password": "wrong"}, **odd)
    newest, failed, *_ = client_for(user).get("/api/v1/me/security-events/").json()["results"]
    assert (failed["event_type"], failed["device_name"], failed["platform"]) == ("login_failed", "Pixel 8", "android")
    assert (newest["device_name"], newest["platform"]) == ("x" * 60, "")
    assert [e["event_type"] for e in client_for(other).get("/api/v1/me/security-events/").json()["results"]] == [
        "register"
    ]


def test_health_endpoints(anon):
    assert anon.get("/api/v1/health/live/").json() == {"status": "ok"}
    res = anon.get("/api/v1/health/ready/")
    assert res.status_code == 200
    assert res.json()["checks"]["database"] == "ok"


def test_openapi_schema_served(make_user, client_for):
    res = client_for(make_user()).get("/api/v1/schema/")
    assert res.status_code == 200
