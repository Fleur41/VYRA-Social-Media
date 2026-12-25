import pytest

from apps.accounts.models import UserSettings
from apps.notifications.models import Notification
from apps.social_graph.services import accept_request, block, follow
from apps.tagging.models import Mention, PostTag
from apps.tagging.services import extract_mentions

pytestmark = pytest.mark.django_db
API = "/api/v1"
V = Notification.Verb


def prefs(user, **fields):
    UserSettings.objects.filter(user=user).update(**fields)


def notes(user, verb):
    return Notification.objects.filter(recipient=user, verb=verb).count()


def test_extract_mentions_handles_punctuation_and_emails():
    text = "Thanks @Amani_K and @amani_k! Mail me@example.com, ping @zuri. Also @ab is too short."
    assert extract_mentions(text) == ["amani_k", "zuri"]


# --- mentions ---------------------------------------------------------------------------
def test_caption_mention_links_and_notifies_once(make_user, client_for):
    author, amani, zuri = make_user("author"), make_user("amani"), make_user("zuri")
    c = client_for(author)
    res = c.post(f"{API}/posts/", {"caption": "Shoot with @amani today"}, format="json")
    assert res.status_code == 201
    assert res.json()["mentions"] == [{"id": str(amani.pk), "username": "amani"}]
    assert notes(amani, V.MENTION) == 1
    post_id = res.json()["id"]
    c.patch(f"{API}/posts/{post_id}/", {"caption": "Shoot with @amani and @zuri today"}, format="json")
    assert notes(amani, V.MENTION) == 1 and notes(zuri, V.MENTION) == 1  # no repeat for amani
    c.patch(f"{API}/posts/{post_id}/", {"caption": "Shoot with @zuri today"}, format="json")
    assert notes(amani, V.MENTION) == 0  # withdrawn with the mention
    body = client_for(zuri).get(f"{API}/posts/{post_id}/").json()
    assert [m["username"] for m in body["mentions"]] == ["zuri"]


def test_mentions_never_reveal_posts_people_cannot_see(make_user, client_for):
    author, outsider, follower = make_user("author", is_private=True), make_user("outsider"), make_user("follower")
    follow(follower, author)
    accept_request(author, follower)
    res = client_for(author).post(f"{API}/posts/", {"caption": "hi @outsider and @follower"}, format="json")
    assert [m["username"] for m in res.json()["mentions"]] == ["follower"]
    assert notes(outsider, V.MENTION) == 0 and notes(follower, V.MENTION) == 1


def test_narrowing_the_audience_drops_mentions(make_user, client_for):
    author, fan = make_user("author"), make_user("fan")
    c = client_for(author)
    post_id = c.post(f"{API}/posts/", {"caption": "for @fan"}, format="json").json()["id"]
    c.patch(f"{API}/posts/{post_id}/", {"visibility": "close_friends"}, format="json")
    assert not Mention.objects.filter(user=fan).exists() and notes(fan, V.MENTION) == 0


def test_mention_settings_blocks_and_notification_preference(make_user, client_for):
    author = make_user("author")
    nobody, picky, picky_fan, blocker, quiet = (
        make_user("nobody_u"),
        make_user("picky"),
        make_user("picky_fan"),
        make_user("blocker"),
        make_user("quiet"),
    )
    prefs(nobody, allow_mentions_from="nobody")
    prefs(picky, allow_mentions_from="following")
    prefs(picky_fan, allow_mentions_from="following")
    follow(picky_fan, author)  # picky_fan follows the author, so the author may mention them
    block(blocker, author)
    prefs(quiet, notify_mentions=False)
    caption = "@nobody_u @picky @picky_fan @blocker @quiet"
    res = client_for(author).post(f"{API}/posts/", {"caption": caption}, format="json")
    assert sorted(m["username"] for m in res.json()["mentions"]) == ["picky_fan", "quiet"]
    assert notes(picky_fan, V.MENTION) == 1
    assert notes(quiet, V.MENTION) == 0  # still linked, just no notification
    assert sum(notes(u, V.MENTION) for u in (nobody, picky, blocker)) == 0


def test_comment_mentions(make_user, client_for):
    author, commenter, friend = make_user("author"), make_user("commenter"), make_user("friend")
    post_id = client_for(author).post(f"{API}/posts/", {"caption": "new photo"}, format="json").json()["id"]
    c = client_for(commenter)
    res = c.post(f"{API}/posts/{post_id}/comments/", {"body": "@friend look at this"}, format="json")
    assert res.status_code == 201 and res.json()["mentions"][0]["username"] == "friend"
    assert notes(friend, V.COMMENT_MENTION) == 1
    listed = c.get(f"{API}/posts/{post_id}/comments/").json()["results"][0]
    assert listed["mentions"] == [{"id": str(friend.pk), "username": "friend"}]
    c.patch(f"{API}/comments/{res.json()['id']}/", {"body": "never mind"}, format="json")
    assert notes(friend, V.COMMENT_MENTION) == 0


# --- tags -------------------------------------------------------------------------------
def _photo_post(client_for, author, image_file, tags=None, **extra):
    c = client_for(author)
    media_id = c.post(f"{API}/media/", {"file": image_file()}, format="multipart").json()["id"]
    body = {"caption": "group photo", "media_ids": [media_id], **extra}
    if tags is not None:
        body["tags"] = tags
    return c.post(f"{API}/posts/", body, format="json"), media_id


def test_tag_people_when_posting(make_user, client_for, image_file):
    author, amani, viewer = make_user("author"), make_user("amani"), make_user("viewer")
    res, media_id = _photo_post(client_for, author, image_file)
    assert res.status_code == 201
    post_id = res.json()["id"]
    res = client_for(author).put(
        f"{API}/posts/{post_id}/tags/",
        {"tags": [{"username": "@Amani", "media_id": media_id, "x": 0.25, "y": 0.6}]},
        format="json",
    )
    assert res.status_code == 200 and res.json()[0]["status"] == "approved"
    assert notes(amani, V.TAG) == 1
    post = client_for(viewer).get(f"{API}/posts/{post_id}/").json()
    assert (
        post["tags"] == [{"user": post["tags"][0]["user"], "media_id": media_id, "x": 0.25, "y": 0.6}]
        and post["tags"][0]["user"]["username"] == "amani"
    )
    tagged = client_for(viewer).get(f"{API}/users/amani/tagged/").json()["results"]
    assert [p["id"] for p in tagged] == [post_id]


def test_tags_in_the_create_request_and_review_flow(make_user, client_for, image_file):
    author, careful, viewer = make_user("author"), make_user("careful"), make_user("viewer")
    prefs(careful, review_tags=True)
    res, _ = _photo_post(client_for, author, image_file, tags=[{"username": "careful"}])
    post_id = res.json()["id"]
    assert res.json()["tags"] == []  # pending tags aren't shown
    assert notes(careful, V.TAG_REQUEST) == 1
    c = client_for(careful)
    [waiting] = c.get(f"{API}/me/tags/pending/").json()["results"]
    assert waiting["post_id"] == post_id and waiting["tagged_by"]["username"] == "author"
    assert waiting["post_thumbnail_url"].startswith("http")
    assert client_for(viewer).get(f"{API}/posts/{post_id}/tags/").json() == []
    assert c.get(f"{API}/posts/{post_id}/tags/").json()[0]["status"] == "pending"  # visible to them
    assert c.post(f"{API}/posts/{post_id}/tags/me/approve/").status_code == 200
    assert notes(careful, V.TAG_REQUEST) == 0 and notes(careful, V.TAG) == 1
    assert len(client_for(viewer).get(f"{API}/posts/{post_id}/").json()["tags"]) == 1


def test_removing_yourself_is_final(make_user, client_for, image_file):
    author, amani = make_user("author"), make_user("amani")
    res, _ = _photo_post(client_for, author, image_file, tags=[{"username": "amani"}])
    post_id = res.json()["id"]
    assert client_for(amani).delete(f"{API}/posts/{post_id}/tags/me/").status_code == 204
    assert notes(amani, V.TAG) == 0
    assert client_for(amani).get(f"{API}/users/amani/tagged/").json()["results"] == []
    again = client_for(author).put(f"{API}/posts/{post_id}/tags/", {"tags": [{"username": "amani"}]}, format="json")
    assert again.status_code == 400 and again.json()["error"]["details"]["tags"] == ["You can't tag @amani."]
    # The author can still edit other tags without the removal coming back.
    make_user("zuri")
    ok = client_for(author).put(f"{API}/posts/{post_id}/tags/", {"tags": [{"username": "zuri"}]}, format="json")
    assert ok.status_code == 200
    assert PostTag.objects.get(post_id=post_id, user=amani).status == PostTag.Status.REMOVED


def test_tagging_rules_share_one_error_message(make_user, client_for, image_file):
    author, other = make_user("author"), make_user("other")
    prefs(make_user("closed"), allow_tags_from="nobody")
    block(make_user("blocker"), author)
    make_user("locked", is_private=True)
    res, _ = _photo_post(client_for, author, image_file, visibility="followers")
    post_id = res.json()["id"]
    c = client_for(author)
    for name in ("closed", "blocker", "locked", "ghost_user", "author"):
        res = c.put(f"{API}/posts/{post_id}/tags/", {"tags": [{"username": name}]}, format="json")
        assert res.status_code == 400 and res.json()["error"]["details"]["tags"] == [f"You can't tag @{name}."], name
    assert client_for(other).put(f"{API}/posts/{post_id}/tags/", {"tags": []}, format="json").status_code == 404
    public, _ = _photo_post(client_for, author, image_file)
    pid = public.json()["id"]
    assert client_for(other).put(f"{API}/posts/{pid}/tags/", {"tags": []}, format="json").status_code == 403


def test_tag_position_must_point_at_the_posts_photo(make_user, client_for, image_file):
    author = make_user("author")
    make_user("amani")
    res, _ = _photo_post(client_for, author, image_file)
    other_post, other_media = _photo_post(client_for, author, image_file)
    c = client_for(author)
    url = f"{API}/posts/{res.json()['id']}/tags/"
    bad = c.put(url, {"tags": [{"username": "amani", "media_id": other_media}]}, format="json")
    assert bad.status_code == 400
    half = c.put(url, {"tags": [{"username": "amani", "x": 0.5}]}, format="json")
    assert half.status_code == 400
    out = c.put(url, {"tags": [{"username": "amani", "x": 1.5, "y": 0.2}]}, format="json")
    assert out.status_code == 400


def test_people_tagged_on_a_photo_leave_with_it(make_user, client_for, image_file):
    author, on_photo, on_post = make_user("author"), make_user("on_photo"), make_user("on_post")
    client = client_for(author)
    a, b = (
        client.post("/api/v1/media/", {"file": image_file(f"{n}.jpg")}, format="multipart").json()["id"] for n in "ab"
    )
    tags = [{"username": "on_photo", "media_id": b, "x": 0.5, "y": 0.5}, {"username": "on_post"}]
    post = client.post("/api/v1/posts/", {"media_ids": [a, b], "tags": tags}, format="json").json()
    assert on_photo.notifications.count() == 1
    assert client.patch(f"/api/v1/posts/{post['id']}/", {"media_ids": [a]}, format="json").status_code == 200
    assert list(PostTag.objects.values_list("user__username", flat=True)) == ["on_post"]
    assert (on_photo.notifications.count(), on_post.notifications.count()) == (0, 1)


def test_tagged_tab_follows_profile_privacy(make_user, client_for, image_file):
    author, locked, stranger = make_user("author"), make_user("locked", is_private=True), make_user("stranger")
    follow(locked, author)
    res, _ = _photo_post(client_for, author, image_file, tags=[{"username": "locked"}])
    assert res.status_code == 201
    assert client_for(stranger).get(f"{API}/users/locked/tagged/").status_code == 403
    assert len(client_for(locked).get(f"{API}/users/locked/tagged/").json()["results"]) == 1


def test_suggestions_only_offer_people_who_allow_it(make_user, client_for):
    me = make_user("me")
    make_user("kim_open")
    prefs(make_user("kim_closed"), allow_mentions_from="nobody")
    prefs(make_user("kim_fan"), allow_mentions_from="following")
    prefs(make_user("kim_notag"), allow_tags_from="nobody")
    follow(me, make_user("kim_friend"))
    follow(make_user("kim_follower"), me)
    UserSettings.objects.filter(user__username="kim_follower").update(allow_mentions_from="following")
    c = client_for(me)
    names = [u["username"] for u in c.get(f"{API}/mentions/suggest/", {"q": "@kim"}).json()]
    assert names[0] == "kim_friend"
    assert set(names) == {"kim_friend", "kim_open", "kim_follower", "kim_notag"}
    tag_names = {u["username"] for u in c.get(f"{API}/mentions/suggest/", {"q": "kim", "for": "tag"}).json()}
    assert "kim_notag" not in tag_names and "kim_closed" in tag_names
