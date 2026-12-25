import io

import pytest
from PIL import Image
from rest_framework.exceptions import ValidationError

from apps.posts.models import Post, PostMedia

pytestmark = pytest.mark.django_db


def upload(client, file, alt_text=""):
    return client.post("/api/v1/media/", {"file": file, "alt_text": alt_text}, format="multipart")


def test_two_step_post_with_media(make_user, client_for, image_file):
    user = make_user("kevin")
    client = client_for(user)
    m1 = upload(client, image_file("a.jpg", exif_gps=True), "Nairobi skyline").json()
    m2 = upload(client, image_file("b.png", fmt="PNG")).json()
    assert m1["width"] == 64
    stored = PostMedia.objects.get(pk=m1["id"])
    with Image.open(io.BytesIO(stored.file.read())) as img:
        assert not img.getexif(), "GPS/EXIF must be stripped"

    res = client.post(
        "/api/v1/posts/",
        {"caption": "Dream bigger! #VYRA #Innovation #Kenya", "media_ids": [m2["id"], m1["id"]]},
        format="json",
    )
    assert res.status_code == 201, res.content
    body = res.json()
    assert [m["id"] for m in body["media"]] == [m2["id"], m1["id"]]
    assert body["hashtags"] == ["vyra", "innovation", "kenya"]
    assert body["is_own"] is True
    # media can't be reused
    again = client.post("/api/v1/posts/", {"caption": "x", "media_ids": [m1["id"]]}, format="json")
    assert again.status_code == 400


def test_sending_a_post_again_never_makes_a_second_one(make_user, client_for, image_file):
    a, b = make_user("a"), make_user("b")
    media = upload(client_for(a), image_file()).json()
    body = {"caption": "Once", "media_ids": [media["id"]], "client_id": "phone-1"}
    first = client_for(a).post("/api/v1/posts/", body, format="json")
    again = client_for(a).post("/api/v1/posts/", body, format="json")
    assert first.status_code == again.status_code == 201
    assert first.json()["id"] == again.json()["id"]
    assert "client_id" not in again.json()
    # ids are per person, and posts without one stay separate
    other = client_for(b).post("/api/v1/posts/", {"caption": "Mine", "client_id": "phone-1"}, format="json")
    assert other.status_code == 201 and other.json()["id"] != first.json()["id"]
    for _ in range(2):
        assert client_for(b).post("/api/v1/posts/", {"caption": "No id"}, format="json").status_code == 201
    assert Post.objects.count() == 4


def test_the_same_post_sent_twice_at_once_answers_with_the_winner(make_user):
    from common.idempotency import create_once

    user = make_user()

    def lose():
        # what the other request did between our check and our insert
        Post.objects.create(author=user, caption="Winner", client_id="x")
        raise ValidationError({"media_ids": ["already used"]})

    # The savepoint takes the winner back here, as both share one connection, so the real error comes out.
    with pytest.raises(ValidationError):
        create_once(Post, author=user, client_id="x", create=lose)
    winner = Post.objects.create(author=user, caption="Winner", client_id="x")
    answers = iter([Post.objects.none(), Post.objects.filter(pk=winner.pk)])

    class Racing:
        class objects:  # noqa: N801
            filter = staticmethod(lambda **kwargs: next(answers))

    def insert():
        return Post.objects.create(author=user, caption="Loser", client_id="x")

    assert create_once(Racing, author=user, client_id="x", create=insert) == winner


def test_cannot_attach_someone_elses_media(make_user, client_for, image_file):
    a, b = make_user("a"), make_user("b")
    media = upload(client_for(a), image_file()).json()
    res = client_for(b).post("/api/v1/posts/", {"caption": "steal", "media_ids": [media["id"]]}, format="json")
    assert res.status_code == 400


def test_post_requires_caption_or_media(make_user, client_for):
    res = client_for(make_user()).post("/api/v1/posts/", {"caption": "   "}, format="json")
    assert res.status_code == 400


def test_upload_rejects_fake_image_and_bad_video(make_user, client_for):
    from django.core.files.uploadedfile import SimpleUploadedFile

    client = client_for(make_user())
    assert upload(client, SimpleUploadedFile("x.jpg", b"nope", content_type="image/jpeg")).status_code == 400
    assert upload(client, SimpleUploadedFile("x.exe", b"MZ..", content_type="video/mp4")).status_code == 400
    ok = upload(client, SimpleUploadedFile("clip.mp4", b"\x00\x00\x00\x18ftypmp42", content_type="video/mp4"))
    assert ok.status_code == 201
    assert ok.json()["media_type"] == "video"


def test_editing_cant_leave_a_post_empty(make_user, client_for, create_post):
    author = make_user("author")
    url = f"/api/v1/posts/{create_post(author, 'just words')['id']}/"
    res = client_for(author).patch(url, {"caption": "  "}, format="json")
    assert res.status_code == 400 and "caption" in res.json()["error"]["details"]
    assert client_for(author).get(url).json()["caption"] == "just words"


def _ids(post):
    return [m["id"] for m in post["media"]]


def test_change_a_posts_photos(make_user, client_for, image_file, django_capture_on_commit_callbacks):
    user, other = make_user("kevin"), make_user("other")
    client = client_for(user)
    a, b, c, d = (upload(client, image_file(f"{n}.jpg")).json()["id"] for n in "abcd")
    post = client.post("/api/v1/posts/", {"media_ids": [a, b, c]}, format="json").json()
    url = f"/api/v1/posts/{post['id']}/"
    gone = PostMedia.objects.get(pk=b).file

    assert client.patch(url, {"media_ids": [a, b, c]}, format="json").json()["edited_at"] is None
    with django_capture_on_commit_callbacks(execute=True):
        res = client.patch(url, {"media_ids": [c, d, a]}, format="json")
    assert res.status_code == 200, res.content
    assert _ids(res.json()) == [c, d, a]
    assert res.json()["edited_at"]
    assert not PostMedia.objects.filter(pk=b).exists()
    assert not gone.storage.exists(gone.name)
    # An answer that got lost: the same edit again changes nothing.
    assert _ids(client.patch(url, {"media_ids": [c, d, a]}, format="json").json()) == [c, d, a]

    theirs = upload(client_for(other), image_file("x.jpg")).json()["id"]
    for bad in ([c, theirs], [c, b]):
        assert client.patch(url, {"media_ids": bad}, format="json").status_code == 400
    assert client_for(other).patch(url, {"media_ids": [c]}, format="json").status_code == 403
    assert client.patch(url, {"media_ids": []}, format="json").status_code == 400
    assert _ids(client.get(url).json()) == [c, d, a]
    # With words, a post can do without photos.
    res = client.patch(url, {"media_ids": [], "caption": "Just words"}, format="json")
    assert (res.status_code, res.json()["media"]) == (200, [])


@pytest.mark.django_db(transaction=True)
def test_a_refused_edit_keeps_the_photo_and_its_file(make_user, client_for, image_file):
    client = client_for(make_user("kevin"))
    a, b = (upload(client, image_file(f"{n}.jpg")).json()["id"] for n in "ab")
    post = client.post("/api/v1/posts/", {"media_ids": [a, b]}, format="json").json()
    body = {"media_ids": [a], "tags": [{"username": "nobody_here"}]}
    assert client.patch(f"/api/v1/posts/{post['id']}/", body, format="json").status_code == 400
    file = PostMedia.objects.get(pk=b).file
    assert file.storage.exists(file.name)


def test_a_reels_video_stays(make_user, client_for, image_file):
    user = make_user("kevin")
    client = client_for(user)
    post = client.post("/api/v1/posts/", {"caption": "x"}, format="json").json()
    Post.objects.filter(pk=post["id"]).update(kind="reel")
    new = upload(client, image_file("a.jpg")).json()["id"]
    assert client.patch(f"/api/v1/posts/{post['id']}/", {"media_ids": [new]}, format="json").status_code == 400


def test_new_videos_must_be_ready(make_user, client_for, create_post):
    user = make_user("kevin")
    post = create_post(user)
    video = PostMedia.objects.create(owner=user, media_type="video", processing_status="pending", file="x.mp4")
    res = client_for(user).patch(f"/api/v1/posts/{post['id']}/", {"media_ids": [str(video.pk)]}, format="json")
    assert res.status_code == 400
    assert "media_ids" in str(res.json())


def test_only_author_can_edit_or_delete(make_user, client_for, create_post):
    author, other = make_user("author"), make_user("other")
    post = create_post(author, "original #old")
    url = f"/api/v1/posts/{post['id']}/"
    assert client_for(other).patch(url, {"caption": "hacked"}, format="json").status_code == 403
    assert client_for(other).delete(url).status_code == 403
    res = client_for(author).patch(url, {"caption": "edited #new"}, format="json")
    assert res.status_code == 200
    assert res.json()["edited_at"] is not None
    assert Post.objects.get(pk=post["id"]).hashtags.get().name == "new"
    assert client_for(author).delete(url).status_code == 204
    assert client_for(author).get(url).status_code == 404


@pytest.mark.parametrize(
    "is_private,visibility,relation,can_see",
    [
        (False, "public", None, True),
        (False, "followers", None, False),
        (False, "followers", "follower", True),
        (False, "close_friends", "follower", False),
        (False, "close_friends", "close_friend", True),
        (True, "public", None, False),
        (True, "public", "pending", False),
        (True, "public", "follower", True),
        (False, "public", "blocked", False),
    ],
)
def test_post_visibility_matrix(make_user, client_for, create_post, is_private, visibility, relation, can_see):
    from apps.social_graph import services as sg

    author = make_user("author", is_private=is_private)
    viewer = make_user("viewer")
    post = create_post(author, visibility=visibility)
    if relation in ("follower", "close_friend"):
        client_for(viewer).post("/api/v1/users/author/follow/")
        if is_private:
            sg.accept_request(author, viewer)
    if relation == "pending":
        client_for(viewer).post("/api/v1/users/author/follow/")
    if relation == "close_friend":
        sg.add_close_friend(author, viewer)
    if relation == "blocked":
        sg.block(author, viewer)

    res = client_for(viewer).get(f"/api/v1/posts/{post['id']}/")
    assert (res.status_code == 200) is can_see
    if not can_see:
        assert res.status_code == 404  # never reveal that a private post exists


def test_feed_contains_followed_and_own_posts_only(make_user, client_for, create_post):
    me, friend, stranger, muted = make_user("me"), make_user("friend"), make_user("stranger"), make_user("muted")
    client = client_for(me)
    client.post("/api/v1/users/friend/follow/")
    client.post("/api/v1/users/muted/follow/")
    client.post("/api/v1/users/muted/mute/")
    mine = create_post(me, "mine")
    theirs = create_post(friend, "friend's")
    hidden = create_post(friend, "hide me")
    create_post(stranger, "stranger")
    create_post(muted, "muted")
    client.post(f"/api/v1/posts/{hidden['id']}/hide/")

    ids = [p["id"] for p in client.get("/api/v1/feed/", {"order": "latest"}).json()["results"]]
    assert ids == [theirs["id"], mine["id"]]
    ranked = [p["id"] for p in client.get("/api/v1/feed/").json()["results"]]
    assert ranked == [mine["id"], theirs["id"]]  # your just-shared post goes on top


def test_feed_pagination_is_stable(make_user, client_for, create_post):
    me = make_user("me")
    created = [create_post(me, f"post {i}")["id"] for i in range(5)]
    client = client_for(me)
    page1 = client.get("/api/v1/feed/", {"page_size": 2, "order": "latest"}).json()
    page2 = client.get(page1["next"]).json()
    page3 = client.get(page2["next"]).json()
    seen = [p["id"] for page in (page1, page2, page3) for p in page["results"]]
    assert seen == list(reversed(created))
    assert page3["next"] is None


def test_archive_hides_from_others_but_not_author(make_user, client_for, create_post):
    author, viewer = make_user("author"), make_user("viewer")
    post = create_post(author)
    client_for(author).patch(f"/api/v1/posts/{post['id']}/", {"is_archived": True}, format="json")
    assert client_for(viewer).get(f"/api/v1/posts/{post['id']}/").status_code == 404
    assert client_for(author).get(f"/api/v1/posts/{post['id']}/").status_code == 200
    archive = client_for(author).get("/api/v1/me/archive/").json()["results"]
    assert [p["id"] for p in archive] == [post["id"]]
    assert client_for(viewer).get("/api/v1/users/author/posts/").json()["results"] == []


def test_repost_attributes_original_and_respects_visibility(make_user, client_for, create_post):
    creator, sharer, viewer = make_user("creator"), make_user("sharer"), make_user("viewer")
    original = create_post(creator, "original")
    res = client_for(sharer).post(f"/api/v1/posts/{original['id']}/repost/", {"caption": "so good"}, format="json")
    assert res.status_code == 201
    repost = res.json()
    assert repost["repost_of"]["author"]["username"] == "creator"
    # reposting a repost still attributes the original creator
    rr = client_for(viewer).post(f"/api/v1/posts/{repost['id']}/repost/", format="json").json()
    assert rr["repost_of"]["id"] == original["id"]
    assert client_for(sharer).post(f"/api/v1/posts/{original['id']}/repost/").status_code == 400  # duplicate
    assert Post.objects.get(pk=original["id"]).repost_count == 2

    # The flag shows on the original and on reposts of it; undoing works from either
    assert client_for(sharer).get(f"/api/v1/posts/{original['id']}/").json()["viewer_has_reposted"] is True
    assert client_for(sharer).get(f"/api/v1/posts/{rr['id']}/").json()["viewer_has_reposted"] is True
    assert client_for(creator).get(f"/api/v1/posts/{original['id']}/").json()["viewer_has_reposted"] is False
    assert client_for(creator).get(f"/api/v1/posts/{original['id']}/").json()["can_repost"] is False
    assert client_for(viewer).get(f"/api/v1/posts/{repost['id']}/").json()["can_repost"] is True
    undo = client_for(viewer).delete(f"/api/v1/posts/{repost['id']}/repost/")
    assert undo.status_code == 200 and undo.json() == {"repost_count": 1}
    assert not Post.objects.filter(pk=rr["id"]).exists()
    assert client_for(viewer).delete(f"/api/v1/posts/{original['id']}/repost/").json() == {"repost_count": 1}
    assert client_for(viewer).get(f"/api/v1/posts/{original['id']}/").json()["viewer_has_reposted"] is False

    followers_only = create_post(creator, "followers", visibility="followers")
    client_for(sharer).post("/api/v1/users/creator/follow/")
    assert client_for(sharer).post(f"/api/v1/posts/{followers_only['id']}/repost/").status_code == 400
    assert client_for(sharer).get(f"/api/v1/posts/{followers_only['id']}/").json()["can_repost"] is False

    # if the original becomes invisible (archived), the repost disappears too
    client_for(creator).patch(f"/api/v1/posts/{original['id']}/", {"is_archived": True}, format="json")
    assert client_for(viewer).get(f"/api/v1/posts/{repost['id']}/").status_code == 404


def test_hashtag_posts(make_user, client_for, create_post):
    me = make_user()
    create_post(me, "Hello #Kenya")
    create_post(me, "no tags")
    res = client_for(me).get("/api/v1/hashtags/kenya/posts/").json()["results"]
    assert len(res) == 1


def test_orphan_media_cleanup(make_user, client_for, image_file):
    from datetime import timedelta

    from django.utils import timezone

    from apps.posts.tasks import cleanup_orphan_media

    user = make_user()
    media = upload(client_for(user), image_file()).json()
    PostMedia.objects.filter(pk=media["id"]).update(created_at=timezone.now() - timedelta(hours=25))
    assert cleanup_orphan_media() == 1
    assert not PostMedia.objects.exists()


def test_user_posts_can_list_only_posts_or_only_reels(make_user, client_for, create_post):
    author, viewer = make_user("author"), make_user("viewer")
    photo = create_post(author, "a photo")
    reel = create_post(author, "a reel")
    Post.objects.filter(pk=reel["id"]).update(kind=Post.Kind.REEL)
    client = client_for(viewer)

    def ids(**params):
        return [p["id"] for p in client.get("/api/v1/users/author/posts/", params).json()["results"]]

    assert ids(kind="reel") == [reel["id"]]
    assert ids(kind="post") == [photo["id"]]
    assert set(ids()) == set(ids(kind="nonsense")) == {photo["id"], reel["id"]}
