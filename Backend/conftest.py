import io

import pytest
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
    def _client(user=None):
        client = APIClient()
        if user is not None:
            client.credentials(HTTP_AUTHORIZATION=f"Bearer {issue_tokens(user)['access']}")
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
