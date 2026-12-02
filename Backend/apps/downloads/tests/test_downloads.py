from urllib.parse import urlparse

import pytest
from django.core import signing as dj_signing

from apps.downloads import signing
from apps.downloads.models import DownloadEvent
from apps.reels.models import Audio

pytestmark = pytest.mark.django_db


@pytest.fixture
def photo_post(client_for, image_file):
    def _make(user, allow_downloads=False, **extra):
        client = client_for(user)
        media = client.post("/api/v1/media/", {"file": image_file()}, format="multipart").json()
        body = {"caption": "Nairobi nights", "media_ids": [media["id"]], "allow_downloads": allow_downloads, **extra}
        return client.post("/api/v1/posts/", body, format="json").json()

    return _make


@pytest.fixture
def reel_with_audio(client_for, upload_video, video_file, django_capture_on_commit_callbacks):
    def _make(user, allow_downloads=True):
        media = upload_video(user, video_file())
        with django_capture_on_commit_callbacks(execute=True):
            reel = (
                client_for(user)
                .post(
                    "/api/v1/reels/create/",
                    {"media_id": media["id"], "caption": "vibes", "allow_downloads": allow_downloads},
                )
                .json()
            )
        return reel

    return _make


def fetch(client, url):
    return client.get(urlparse(url).path)


def test_download_allowed_when_creator_permits(make_user, client_for, photo_post, anon):
    creator, fan = make_user("creator"), make_user("fan")
    post = photo_post(creator, allow_downloads=True)
    res = client_for(fan).post(f"/api/v1/posts/{post['id']}/download/")
    assert res.status_code == 200, res.content
    body = res.json()
    assert body["attribution"] == "@creator on VYRA"
    assert body["expires_in"] == 300
    item = body["items"][0]
    assert item["filename"].startswith("vyra_creator_")
    file_res = fetch(anon, item["url"])  # signed link works without a bearer token
    assert file_res.status_code == 200
    assert file_res["Content-Disposition"].startswith("attachment")
    assert DownloadEvent.objects.filter(user=fan, kind="media").count() == 1


def test_download_denied_when_creator_disallows(make_user, client_for, photo_post):
    creator, fan = make_user("creator"), make_user("fan")
    post = photo_post(creator, allow_downloads=False)
    res = client_for(fan).post(f"/api/v1/posts/{post['id']}/download/")
    assert res.status_code == 403
    assert res.json()["error"]["details"]["reason"] == "creator_disabled_downloads"
    assert client_for(creator).post(f"/api/v1/posts/{post['id']}/download/").status_code == 200  # own post


def test_cannot_download_invisible_post(make_user, client_for, photo_post):
    creator, outsider = make_user("creator", is_private=True), make_user("outsider")
    post = photo_post(creator, allow_downloads=True)
    assert client_for(outsider).post(f"/api/v1/posts/{post['id']}/download/").status_code == 404


def test_signed_link_rechecks_permission_and_expires(make_user, client_for, photo_post, anon, settings):
    creator, fan = make_user("creator"), make_user("fan")
    post = photo_post(creator, allow_downloads=True)
    url = client_for(fan).post(f"/api/v1/posts/{post['id']}/download/").json()["items"][0]["url"]
    client_for(creator).patch(f"/api/v1/posts/{post['id']}/", {"allow_downloads": False}, format="json")
    assert fetch(anon, url).status_code == 404  # creator changed their mind
    assert fetch(anon, "/api/v1/downloads/forged-token/").status_code == 404

    client_for(creator).patch(f"/api/v1/posts/{post['id']}/", {"allow_downloads": True}, format="json")
    settings.DOWNLOAD_LINK_TTL_SECONDS = -1  # everything is already expired
    with pytest.raises(dj_signing.SignatureExpired):
        signing.read_token(urlparse(url).path.rstrip("/").rsplit("/", 1)[-1])
    assert fetch(anon, url).status_code == 404


def test_audio_download_rules(make_user, client_for, reel_with_audio, anon):
    creator, fan = make_user("creator"), make_user("fan")
    reel = reel_with_audio(creator, allow_downloads=True)
    url = f"/api/v1/posts/{reel['id']}/download-audio/"
    res = client_for(fan).post(url)
    assert res.status_code == 200, res.content
    assert res.json()["items"][0]["media_type"] == "audio"
    assert fetch(anon, res.json()["items"][0]["url"]).status_code == 200

    Audio.objects.update(allow_download=False)
    assert client_for(fan).post(url).json()["error"]["details"]["reason"] == "creator_disabled_audio_download"
    Audio.objects.update(allow_download=True, is_original=False)  # e.g. licensed music
    assert client_for(fan).post(url).json()["error"]["details"]["reason"] == "audio_not_licensed_for_export"


def test_audio_download_on_photo_post(make_user, client_for, photo_post):
    user = make_user()
    post = photo_post(user, allow_downloads=True)
    res = client_for(user).post(f"/api/v1/posts/{post['id']}/download-audio/")
    assert res.json()["error"]["details"]["reason"] == "no_audio"


def test_post_actions_sheet(make_user, client_for, photo_post, settings):
    creator, fan = make_user("creator"), make_user("fan")
    post = photo_post(creator, allow_downloads=False)
    actions = {a["action"]: a for a in client_for(fan).get(f"/api/v1/posts/{post['id']}/actions/").json()}
    assert actions["save"]["enabled"] is True
    assert actions["download_media"] == {
        "action": "download_media",
        "enabled": False,
        "reason": "creator_disabled_downloads",
    }
    assert actions["download_audio"]["reason"] == "no_audio"
    assert actions["translate_caption"]["enabled"] is True
    assert actions["find_similar"]["enabled"] is True
    assert actions["report"]["enabled"] is True

    own = {a["action"]: a for a in client_for(creator).get(f"/api/v1/posts/{post['id']}/actions/").json()}
    assert own["download_media"]["enabled"] is True
    assert own["report"] == {"action": "report", "enabled": False, "reason": "own_post"}

    settings.TRANSLATION_PROVIDER = "disabled"
    actions = {a["action"]: a for a in client_for(fan).get(f"/api/v1/posts/{post['id']}/actions/").json()}
    assert actions["translate_caption"]["reason"] == "translation_unavailable"
