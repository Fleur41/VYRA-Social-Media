import io

import pytest
from django.core.files.uploadedfile import SimpleUploadedFile
from django.core.management import call_command
from PIL import Image, ImageDraw

from apps.posts.models import PostMedia
from apps.visual_search.hashing import dhash, hamming

pytestmark = pytest.mark.django_db


def pattern(kind, size=(200, 150), fmt="JPEG"):
    """Distinct synthetic pictures: horizontal gradient, vertical gradient, checkerboard."""
    img = Image.new("RGB", size)
    draw = ImageDraw.Draw(img)
    w, h = size
    for i in range(w if kind != "vertical" else h):
        shade = int(255 * i / (w if kind != "vertical" else h))
        if kind == "horizontal":
            draw.line([(i, 0), (i, h)], fill=(shade, 80, 200))
        elif kind == "vertical":
            draw.line([(0, i), (w, i)], fill=(shade, shade, 40))
    if kind == "checker":
        for x in range(0, w, 25):
            for y in range(0, h, 25):
                if (x // 25 + y // 25) % 2:
                    draw.rectangle([x, y, x + 24, y + 24], fill=(255, 255, 255))
    buf = io.BytesIO()
    img.save(buf, format=fmt)
    return SimpleUploadedFile(f"{kind}.jpg", buf.getvalue(), content_type="image/jpeg")


@pytest.fixture
def picture_post(client_for):
    def _make(user, kind, caption="", **extra):
        client = client_for(user)
        media = client.post("/api/v1/media/", {"file": pattern(kind)}, format="multipart").json()
        return client.post(
            "/api/v1/posts/", {"caption": caption, "media_ids": [media["id"]], **extra}, format="json"
        ).json()

    return _make


def test_dhash_is_robust_to_resize_and_recompression():
    a = dhash(pattern("horizontal", size=(200, 150)))
    b = dhash(pattern("horizontal", size=(640, 480), fmt="PNG"))
    c = dhash(pattern("checker"))
    assert hamming(a, b) <= 4
    assert hamming(a, c) > 20


def test_find_similar_from_post(make_user, client_for, picture_post):
    a, b, viewer = make_user("a"), make_user("b"), make_user("viewer")
    source = picture_post(a, "horizontal", "Sunset #Nairobi")
    twin = picture_post(b, "horizontal", "Same vibe #Travel")
    picture_post(b, "checker", "Different")
    res = client_for(viewer).get(f"/api/v1/posts/{source['id']}/similar/")
    assert res.status_code == 200, res.content
    body = res.json()
    assert [r["post"]["id"] for r in body["results"]] == [twin["id"]]
    assert body["results"][0]["similarity"] > 0.9
    assert body["related_hashtags"] == ["nairobi", "travel"]


def test_search_never_returns_content_viewer_cannot_see(make_user, client_for, picture_post):
    viewer = make_user("viewer")
    source = picture_post(make_user("a"), "horizontal")
    picture_post(make_user("private", is_private=True), "horizontal")
    picture_post(make_user("followers"), "horizontal", visibility="followers")
    blocker = make_user("blocker")
    picture_post(blocker, "horizontal")
    client_for(blocker).post("/api/v1/users/viewer/block/")
    res = client_for(viewer).get(f"/api/v1/posts/{source['id']}/similar/").json()
    assert res["results"] == []


def test_search_by_uploaded_image_is_not_stored(make_user, client_for, picture_post):
    viewer = make_user("viewer")
    target = picture_post(make_user("a"), "vertical")
    before = PostMedia.objects.count()
    res = client_for(viewer).post(
        "/api/v1/visual-search/", {"image": pattern("vertical", size=(320, 240))}, format="multipart"
    )
    assert res.status_code == 200, res.content
    body = res.json()
    assert [r["post"]["id"] for r in body["results"]] == [target["id"]]
    assert "not saved" in body["privacy_notice"]
    assert PostMedia.objects.count() == before


def test_visual_search_rejects_non_images(make_user, client_for):
    bogus = SimpleUploadedFile("x.jpg", b"nope", content_type="image/jpeg")
    assert (
        client_for(make_user()).post("/api/v1/visual-search/", {"image": bogus}, format="multipart").status_code == 400
    )


def test_text_post_cannot_be_searched(make_user, client_for, create_post):
    user = make_user()
    post = create_post(user, "just text")
    assert client_for(user).get(f"/api/v1/posts/{post['id']}/similar/").status_code == 400


def test_video_thumbnails_are_fingerprinted(make_user, upload_video, video_file):
    media = upload_video(make_user(), video_file())
    assert PostMedia.objects.get(pk=media["id"]).phash


def test_backfill_command(make_user, picture_post):
    picture_post(make_user(), "checker")
    PostMedia.objects.update(phash="")
    call_command("backfill_fingerprints")
    assert PostMedia.objects.exclude(phash="").count() == 1
