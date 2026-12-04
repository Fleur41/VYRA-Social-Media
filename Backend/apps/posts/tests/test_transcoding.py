"""Videos are transcoded to MP4 without metadata; smaller versions are made; originals are deleted."""

import json
import shutil
import subprocess
import tempfile

import pytest
from django.core.files.storage import default_storage

from apps.messaging.models import Attachment
from apps.posts.models import MediaRendition, PostMedia
from apps.social_graph.services import follow
from apps.stories.models import Story

pytestmark = [
    pytest.mark.django_db,
    pytest.mark.skipif(not shutil.which("ffmpeg"), reason="ffmpeg not installed"),
]
API = "/api/v1"
PHONE_METADATA = {"location": "+01.2921+036.8219/", "comment": "secret-device-note", "title": "IMG_0420"}


def tags_of(field_file):
    """Container and stream tags of a stored video, as ffprobe sees them."""
    with field_file.open("rb") as src, tempfile.NamedTemporaryFile(suffix=".mp4") as tmp:
        tmp.write(src.read())
        tmp.flush()
        out = subprocess.run(
            ["ffprobe", "-v", "error", "-print_format", "json", "-show_format", "-show_streams", tmp.name],
            capture_output=True,
            check=True,
        )
    data = json.loads(out.stdout)
    tags = dict(data["format"].get("tags", {}))
    for stream in data["streams"]:
        tags.update(stream.get("tags", {}))
    return tags, data


def test_post_video_loses_its_metadata_and_gets_smaller_versions(make_user, upload_video, video_file):
    raw = video_file(seconds=2, size="1280x720", metadata=PHONE_METADATA, name="IMG_0420.mov")
    raw.content_type = "video/quicktime"
    media = upload_video(make_user("maker"), raw)
    assert media["processing_status"] == "ready", media
    row = PostMedia.objects.get(pk=media["id"])
    assert row.file.name.endswith(".mp4")
    tags, data = tags_of(row.file)
    joined = json.dumps(tags)
    assert "location" not in tags and "secret-device-note" not in joined and "IMG_0420" not in joined
    video = next(s for s in data["streams"] if s["codec_type"] == "video")
    assert video["codec_name"] == "h264" and (video["width"], video["height"]) == (1280, 720)
    assert [(r["label"], r["height"]) for r in media["renditions"]] == [("480p", 480)]
    assert default_storage.exists(MediaRendition.objects.get().file.name)
    # Only the processed files remain: the upload with the phone's metadata is gone.
    stored = default_storage.listdir(f"posts/{row.owner_id}")[1]
    assert sorted(name.rsplit(".", 1)[-1] for name in stored) == ["mp4", "mp4"]


def test_small_videos_get_no_extra_versions_and_portrait_stays_portrait(make_user, upload_video, video_file):
    media = upload_video(make_user("maker"), video_file(size="320x568"))
    assert media["renditions"] == [] and (media["width"], media["height"]) == (320, 568)


def test_large_videos_are_capped_at_1080(make_user, upload_video, video_file, settings):
    settings.VIDEO_RENDITIONS = [360, 240]  # same rule, smaller numbers to keep the test fast
    media = upload_video(make_user("maker"), video_file(size="640x480"))
    assert (media["width"], media["height"]) == (480, 360)
    assert [r["label"] for r in media["renditions"]] == ["240p"]


def test_unreadable_video_fails_without_being_shown(make_user, client_for, django_capture_on_commit_callbacks):
    from django.core.files.uploadedfile import SimpleUploadedFile

    bad = SimpleUploadedFile("broken.mp4", b"not really a video" * 100, content_type="video/mp4")
    with django_capture_on_commit_callbacks(execute=True):
        res = client_for(make_user("maker")).post(f"{API}/media/", {"file": bad}, format="multipart")
    assert PostMedia.objects.get(pk=res.json()["id"]).processing_status == "failed"


def test_video_stories_wait_for_processing_and_lose_metadata(make_user, client_for, video_file):
    # The upload's on-commit hook doesn't run here, so the story stays pending until the task is called.
    author, fan = make_user("author"), make_user("fan")
    follow(fan, author)
    clip = video_file(size="320x568", metadata=PHONE_METADATA)
    res = client_for(author).post(f"{API}/stories/", {"file": clip}, format="multipart")  # worker not run yet
    sid = res.json()["id"]
    assert res.json()["processing_status"] == "pending"
    assert client_for(fan).get(f"{API}/stories/{sid}/").status_code == 404  # only the author sees it
    assert client_for(author).get(f"{API}/stories/{sid}/").status_code == 200

    from apps.stories.tasks import process_story_video

    assert process_story_video(sid) == "ready"
    story = Story.objects.get(pk=sid)
    tags, _ = tags_of(story.media)
    assert "location" not in tags and story.media.name.endswith(".mp4")
    assert client_for(fan).get(f"{API}/stories/{sid}/").status_code == 200


def test_message_videos_are_processed_before_others_can_open_them(make_user, client_for, video_file):
    sender, friend = make_user("sender"), make_user("friend")
    follow(friend, sender)
    s = client_for(sender)
    clip = video_file(metadata=PHONE_METADATA)
    up = s.post(f"{API}/messages/attachments/", {"file": clip}, format="multipart").json()
    assert up["processing_status"] == "pending"
    conv = s.post(f"{API}/conversations/direct/", {"username": "friend"}).json()
    sent = s.post(f"{API}/conversations/{conv['id']}/messages/", {"attachment_id": up["id"]}, format="json")
    assert sent.status_code == 201  # sending doesn't wait
    file_url = f"{API}/messages/attachments/{up['id']}/"
    assert client_for(friend).get(file_url).status_code == 409  # never the original
    assert s.get(file_url).status_code == 200  # your own upload

    from apps.messaging.tasks import process_attachment_video

    assert process_attachment_video(up["id"]) == "ready"
    attachment = Attachment.objects.get(pk=up["id"])
    tags, _ = tags_of(attachment.file)
    assert "location" not in tags and attachment.content_type == "video/mp4"
    assert attachment.original_name.endswith(".mp4")
    assert client_for(friend).get(file_url).status_code == 200
