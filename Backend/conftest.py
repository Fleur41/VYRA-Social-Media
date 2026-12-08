import io
import shutil
import subprocess
import tempfile
from pathlib import Path

import msgpack
import pytest
from channels.layers import InMemoryChannelLayer
from django.core.cache import cache
from django.core.files.uploadedfile import SimpleUploadedFile
from PIL import Image
from rest_framework.test import APIClient

from apps.accounts.services import issue_tokens, register_user


@pytest.fixture(autouse=True)
def _clear_cache():
    cache.clear()  # throttle counters live in the cache
    yield
    cache.clear()


@pytest.fixture
def make_user(db):
    counter = {"n": 0}

    def _make(username=None, *, is_private=False, password="Str0ng-pass-123", **extra):
        counter["n"] += 1
        username = username or f"user{counter['n']}"
        user = register_user(username=username, email=f"{username}@example.com", password=password, **extra)
        if is_private:
            user.is_private = True
            user.save(update_fields=["is_private"])
        return user

    return _make


@pytest.fixture
def client_for():
    def _client(user=None, mfa=True):
        # mfa=True: tokens as after a two-factor sign-in, so staff tests reach staff endpoints.
        client = APIClient()
        if user is not None:
            client.credentials(HTTP_AUTHORIZATION=f"Bearer {issue_tokens(user, mfa=mfa)['access']}")
        return client

    return _client


@pytest.fixture
def anon():
    return APIClient()


def make_image(name="photo.jpg", fmt="JPEG", size=(64, 48), exif_gps=False):
    buf = io.BytesIO()
    img = Image.new("RGB", size, (120, 40, 200))
    kwargs = {}
    if exif_gps:
        exif = Image.Exif()
        exif[0x010F] = "SecretCameraMaker"  # Make
        exif[0x8825] = {2: (1.0, 17.0, 0.0), 4: (36.0, 49.0, 0.0)}  # GPSInfo
        kwargs["exif"] = exif
    img.save(buf, format=fmt, **kwargs)
    content_type = {"JPEG": "image/jpeg", "PNG": "image/png"}[fmt]
    return SimpleUploadedFile(name, buf.getvalue(), content_type=content_type)


@pytest.fixture
def image_file():
    return make_image


@pytest.fixture
def create_post(client_for):
    def _create(user, caption="Hello VYRA", **fields):
        res = client_for(user).post("/api/v1/posts/", {"caption": caption, **fields}, format="json")
        assert res.status_code == 201, res.content
        return res.json()

    return _create


def make_video(seconds=2, size="320x568", audio=True, name="clip.mp4", metadata=None):
    """Generate a real tiny MP4 with ffmpeg (tests needing it are skipped without ffmpeg)."""
    if not shutil.which("ffmpeg"):
        pytest.skip("ffmpeg not installed")
    with tempfile.TemporaryDirectory() as tmp:
        out = Path(tmp) / name
        cmd = ["ffmpeg", "-v", "error", "-y", "-f", "lavfi", "-i", f"testsrc=duration={seconds}:size={size}:rate=10"]
        if audio:
            cmd += ["-f", "lavfi", "-i", f"sine=frequency=440:duration={seconds}", "-c:a", "aac", "-shortest"]
        for key, value in (metadata or {}).items():  # e.g. {"location": "+01.29+036.82/"} like a phone writes
            cmd += ["-metadata", f"{key}={value}"]
        cmd += ["-c:v", "libx264", "-pix_fmt", "yuv420p", str(out)]
        subprocess.run(cmd, check=True, capture_output=True)
        return SimpleUploadedFile(name, out.read_bytes(), content_type="video/mp4")


@pytest.fixture
def video_file():
    return make_video


@pytest.fixture
def upload_video(client_for, django_capture_on_commit_callbacks):
    """Upload a video and run the processing task (Celery is eager in tests)."""

    def _upload(user, file):
        with django_capture_on_commit_callbacks(execute=True):
            res = client_for(user).post("/api/v1/media/", {"file": file}, format="multipart")
        assert res.status_code == 201, res.content
        return client_for(user).get(f"/api/v1/media/{res.json()['id']}/").json()

    return _upload


@pytest.fixture(autouse=True)
def events_fit_redis(monkeypatch):
    """Tests send events in memory, which accepts anything. Redis doesn't, so fail here as it would in production."""
    original = InMemoryChannelLayer.group_send

    async def group_send(self, group, message):
        msgpack.packb(message)
        await original(self, group, message)

    monkeypatch.setattr(InMemoryChannelLayer, "group_send", group_send)
