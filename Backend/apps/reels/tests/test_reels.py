import pytest

from apps.accounts.models import UserSettings
from apps.notifications.models import Notification
from apps.reels.models import Audio

pytestmark = pytest.mark.django_db


@pytest.fixture
def make_reel(client_for, upload_video, video_file, django_capture_on_commit_callbacks):
    def _make(user, caption="Good vibes only #Music", audio=True, **extra):
        media = upload_video(user, video_file(audio=audio))
        with django_capture_on_commit_callbacks(execute=True):
            res = client_for(user).post("/api/v1/reels/create/", {"media_id": media["id"], "caption": caption, **extra})
        assert res.status_code == 201, res.content
        detail = client_for(user).get(f"/api/v1/reels/{res.json()['id']}/")
        return detail.json()

    return _make


def test_create_reel_extracts_original_audio(make_user, make_reel):
    creator = make_user("vibeswith_kenya")
    reel = make_reel(creator)
    assert reel["kind"] == "reel"
    assert reel["media"][0]["media_type"] == "video"
    assert reel["audio"]["title"] == "Original audio – vibeswith_kenya"
    assert reel["audio"]["creator"]["username"] == "vibeswith_kenya"
    audio = Audio.objects.get()
    assert audio.file.size > 0
    assert audio.original_reel_id is not None


def test_sending_a_reel_again_never_makes_a_second_one(make_user, client_for, upload_video, video_file):
    user = make_user()
    body = {"media_id": upload_video(user, video_file())["id"], "client_id": "phone-1"}
    ids = {client_for(user).post("/api/v1/reels/create/", body).json()["id"] for _ in range(2)}
    assert len(ids) == 1


def test_silent_reel_has_no_audio(make_user, make_reel):
    reel = make_reel(make_user(), audio=False)
    assert reel["audio"] is None
    assert not Audio.objects.exists()


def test_reel_requires_a_single_video(make_user, client_for, image_file):
    user = make_user()
    image = client_for(user).post("/api/v1/media/", {"file": image_file()}, format="multipart").json()
    res = client_for(user).post("/api/v1/reels/create/", {"media_id": image["id"]})
    assert res.status_code == 400


def test_reel_too_long(make_user, client_for, upload_video, video_file, settings):
    settings.MAX_REEL_SECONDS = 1
    user = make_user()
    media = upload_video(user, video_file(seconds=2))
    assert client_for(user).post("/api/v1/reels/create/", {"media_id": media["id"]}).status_code == 400


def test_reuse_audio_with_attribution(make_user, client_for, make_reel, upload_video, video_file):
    creator, fan = make_user("creator"), make_user("fan")
    original = make_reel(creator)
    audio_id = original["audio"]["id"]
    remix = make_reel(fan, caption="using this sound", audio_id=audio_id)
    assert remix["audio"]["id"] == audio_id
    assert remix["audio"]["creator"]["username"] == "creator"
    assert Audio.objects.get(pk=audio_id).use_count == 2
    reels = client_for(fan).get(f"/api/v1/audio/{audio_id}/reels/").json()["results"]
    assert {r["id"] for r in reels} == {original["id"], remix["id"]}


def test_creator_can_disable_audio_reuse(make_user, client_for, make_reel, upload_video, video_file):
    creator, fan = make_user("creator"), make_user("fan")
    audio_id = make_reel(creator)["audio"]["id"]
    assert client_for(fan).patch(f"/api/v1/audio/{audio_id}/", {"allow_reuse": False}).status_code == 403
    assert client_for(creator).patch(f"/api/v1/audio/{audio_id}/", {"allow_reuse": False}).status_code == 200
    media = upload_video(fan, video_file())
    res = client_for(fan).post("/api/v1/reels/create/", {"media_id": media["id"], "audio_id": audio_id})
    assert res.status_code == 400


def test_reels_feed_respects_privacy_mute_and_hide(make_user, client_for, make_reel, create_post):
    viewer = make_user("viewer")
    public_reel = make_reel(make_user("public"))
    make_reel(make_user("private", is_private=True))
    muted = make_user("muted")
    make_reel(muted)
    hidden = make_reel(make_user("other"))
    create_post(make_user("photos"), "not a reel")
    client = client_for(viewer)
    client.post("/api/v1/users/muted/mute/")
    client.post(f"/api/v1/posts/{hidden['id']}/hide/")
    ids = [r["id"] for r in client.get("/api/v1/reels/").json()["results"]]
    assert ids == [public_reel["id"]]


def test_reels_reuse_post_interactions(make_user, client_for, make_reel):
    creator, fan = make_user("creator"), make_user("fan")
    reel = make_reel(creator)
    client = client_for(fan)
    assert client.post(f"/api/v1/posts/{reel['id']}/like/").json()["like_count"] == 1
    assert client.post(f"/api/v1/posts/{reel['id']}/comments/", {"body": "🔥"}).status_code == 201
    assert client.post(f"/api/v1/posts/{reel['id']}/save/").status_code == 204
    detail = client.get(f"/api/v1/reels/{reel['id']}/").json()
    assert (detail["like_count"], detail["comment_count"], detail["viewer_has_saved"]) == (1, 1, True)


def test_regular_post_is_not_a_reel(make_user, client_for, create_post):
    user = make_user()
    post = create_post(user)
    assert client_for(user).get(f"/api/v1/reels/{post['id']}/").status_code == 404


@pytest.fixture
def reel_during_processing(client_for, video_file, monkeypatch):
    """Creates the reel after the worker has read the upload but before it has saved the result."""
    from apps.posts import video
    from apps.posts.tasks import process_video

    def _make(user, **extra):
        client = client_for(user)
        media = client.post("/api/v1/media/", {"file": video_file(seconds=2)}, format="multipart").json()
        reels, told, transcode = [], [], video.transcode

        def transcode_slowly(*args, **kwargs):
            if not reels:
                body = {"media_id": media["id"], **extra}
                reels.append(client.post("/api/v1/reels/create/", body, format="json").json())
                told.extend(Notification.objects.values_list("verb", flat=True))
            return transcode(*args, **kwargs)

        monkeypatch.setattr(video, "transcode", transcode_slowly)
        process_video(media["id"])
        assert told == []  # nobody else can open the reel yet
        return client.get(f"/api/v1/reels/{reels[0]['id']}/").json()

    return _make


def test_reel_created_while_its_video_is_processed_keeps_it(make_user, reel_during_processing):
    reel = reel_during_processing(make_user())
    assert [m["processing_status"] for m in reel["media"]] == ["ready"]


def test_reel_created_while_its_video_is_processed_keeps_the_limit(make_user, reel_during_processing, settings):
    settings.MAX_REEL_SECONDS = 1
    reel = reel_during_processing(make_user())
    assert reel["media"][0]["processing_status"] == "failed"
    assert "1 seconds" in reel["media"][0]["processing_error"]


def test_people_in_a_reel_are_told_once_its_video_is_ready(make_user, client_for, reel_during_processing):
    amani, zuri = make_user("amani"), make_user("zuri")
    make_user("kofi")
    UserSettings.objects.filter(user=zuri).update(review_tags=True)
    tags = [{"username": "amani"}, {"username": "zuri"}]
    reel = reel_during_processing(make_user(), caption="With @kofi", tags=tags)
    assert [t["user"]["username"] for t in reel["tags"]] == ["amani"]
    assert [m["username"] for m in reel["mentions"]] == ["kofi"]
    told = set(Notification.objects.values_list("recipient__username", "verb"))
    assert told == {("amani", "tag"), ("zuri", "tag_request"), ("kofi", "mention")}
    assert client_for(amani).get(f"/api/v1/reels/{reel['id']}/").status_code == 200


def test_nobody_is_told_about_a_reel_whose_video_fails(make_user, reel_during_processing, settings):
    settings.MAX_REEL_SECONDS = 1
    make_user("amani")
    reel_during_processing(make_user(), tags=[{"username": "amani"}])
    assert not Notification.objects.exists()


def test_a_refused_tag_stops_the_reel(make_user, client_for, upload_video, video_file):
    creator, amani = make_user("creator"), make_user("amani")
    UserSettings.objects.filter(user=amani).update(allow_tags_from="nobody")
    media = upload_video(creator, video_file())
    body = {"media_id": media["id"], "tags": [{"username": "amani"}]}
    res = client_for(creator).post("/api/v1/reels/create/", body, format="json")
    assert res.status_code == 400 and "tags" in res.json()["error"]["details"]
    body["tags"] = []
    assert client_for(creator).post("/api/v1/reels/create/", body, format="json").status_code == 201


def test_reels_say_whether_you_follow_the_author(make_user, client_for, make_reel):
    make_reel(make_user("creator"))
    client = client_for(make_user("fan"))
    assert client.get("/api/v1/reels/").json()["results"][0]["viewer_follows_author"] is False
    client.post("/api/v1/users/creator/follow/")
    assert client.get("/api/v1/reels/").json()["results"][0]["viewer_follows_author"] is True


def test_a_reused_sound_replaces_the_videos_own(make_user, make_reel):
    from apps.posts import video
    from apps.posts.models import Post

    creator, fan = make_user("creator"), make_user("fan")
    audio_id = make_reel(creator)["audio"]["id"]
    # A silent video takes the sound, keeping its own length.
    remix = make_reel(fan, audio=False, audio_id=audio_id)
    media = Post.objects.get(pk=remix["id"]).media.get()
    assert media.has_audio
    with video.local_copy(media.file, suffix=".mp4") as path:
        info = video.probe(path)
    assert info.has_audio
    assert abs(info.duration - media.duration_seconds) < 0.2
    assert Audio.objects.count() == 1  # no new "original audio" for the remix


def test_the_original_reel_keeps_its_own_sound(make_user, make_reel):
    from apps.posts.models import Post
    from apps.reels.services import apply_reused_audio

    reel = Post.objects.get(pk=make_reel(make_user())["id"])
    assert apply_reused_audio(reel) is False


def test_a_sound_that_cant_be_added_leaves_the_reel_as_it_was(make_user, make_reel, monkeypatch):
    from apps.posts import video
    from apps.posts.models import Post

    def fail(*args, **kwargs):
        raise video.VideoProcessingError("no")

    monkeypatch.setattr(video, "replace_audio", fail)
    creator, fan = make_user("creator"), make_user("fan")
    audio_id = make_reel(creator)["audio"]["id"]
    remix = make_reel(fan, audio=False, audio_id=audio_id)
    media = Post.objects.get(pk=remix["id"]).media.get()
    assert not media.has_audio
    assert remix["audio"]["id"] == audio_id
