import pytest
from django.core.files.uploadedfile import SimpleUploadedFile

from apps.posts.models import PostMedia

pytestmark = pytest.mark.django_db


def test_video_is_processed_with_metadata_and_thumbnail(make_user, upload_video, video_file):
    media = upload_video(make_user(), video_file(seconds=2, size="320x568"))
    assert media["processing_status"] == "ready"
    assert media["media_type"] == "video"
    assert (media["width"], media["height"]) == (320, 568)
    assert 1.5 < media["duration_seconds"] < 2.5
    assert media["has_audio"] is True
    assert media["thumbnail_url"]


def test_silent_video_has_no_audio(make_user, upload_video, video_file):
    media = upload_video(make_user(), video_file(audio=False))
    assert media["processing_status"] == "ready"
    assert media["has_audio"] is False


def test_corrupt_video_fails_processing(make_user, upload_video):
    bogus = SimpleUploadedFile("clip.mp4", b"\x00\x00\x00\x18ftypmp42garbage", content_type="video/mp4")
    media = upload_video(make_user(), bogus)
    assert media["processing_status"] == "failed"
    assert media["processing_error"]


def test_too_long_video_fails(make_user, upload_video, video_file, settings):
    settings.MAX_VIDEO_SECONDS = 1
    media = upload_video(make_user(), video_file(seconds=2))
    assert media["processing_status"] == "failed"
    assert "longer than" in media["processing_error"]


def test_unprocessed_video_post_visible_only_to_author(make_user, client_for, image_file):
    author, viewer = make_user("author"), make_user("viewer")
    client = client_for(author)
    # upload without running the on_commit hook -> stays pending
    media = client.post(
        "/api/v1/media/",
        {"file": SimpleUploadedFile("v.mp4", b"\x00", content_type="video/mp4")},
        format="multipart",
    ).json()
    assert media["processing_status"] == "pending"
    post = client.post("/api/v1/posts/", {"caption": "wait", "media_ids": [media["id"]]}, format="json").json()
    assert client.get(f"/api/v1/posts/{post['id']}/").status_code == 200
    assert client_for(viewer).get(f"/api/v1/posts/{post['id']}/").status_code == 404
    PostMedia.objects.filter(pk=media["id"]).update(processing_status="ready")
    assert client_for(viewer).get(f"/api/v1/posts/{post['id']}/").status_code == 200


def test_media_detail_is_owner_only(make_user, client_for, image_file):
    owner, other = make_user("owner"), make_user("other")
    media = client_for(owner).post("/api/v1/media/", {"file": image_file()}, format="multipart").json()
    assert client_for(other).get(f"/api/v1/media/{media['id']}/").status_code == 404


def test_owner_can_describe_media_before_and_after_posting(make_user, client_for, image_file):
    owner, other = make_user("owner"), make_user("other")
    client = client_for(owner)
    media = client.post("/api/v1/media/", {"file": image_file()}, format="multipart").json()
    url = f"/api/v1/media/{media['id']}/"

    res = client.patch(url, {"alt_text": "  A red bus in Nairobi  "}, format="json")
    assert res.status_code == 200
    assert res.json()["alt_text"] == "A red bus in Nairobi"

    client.post("/api/v1/posts/", {"caption": "", "media_ids": [media["id"]]}, format="json")
    assert client.patch(url, {"alt_text": "A red bus"}, format="json").status_code == 200
    assert PostMedia.objects.get(pk=media["id"]).alt_text == "A red bus"

    assert client_for(other).patch(url, {"alt_text": "mine now"}, format="json").status_code == 404
    assert client.patch(url, {"alt_text": "x" * 501}, format="json").status_code == 400
