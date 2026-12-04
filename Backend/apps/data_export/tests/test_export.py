import io
import json
import zipfile
from datetime import timedelta

import pytest
from django.test import override_settings
from django.utils import timezone

from apps.data_export import services
from apps.data_export.models import DataExport
from apps.moderation.models import ModerationAction
from apps.notifications.models import Device

pytestmark = pytest.mark.django_db
API = "/api/v1"
PASSWORD = {"password": "Str0ng-pass-123"}


@pytest.fixture
def export_for(client_for, django_capture_on_commit_callbacks):
    def _export(user):
        client = client_for(user)
        with django_capture_on_commit_callbacks(execute=True):
            res = client.post(f"{API}/me/export/", PASSWORD)
        assert res.status_code == 202, res.content
        status = client.get(f"{API}/me/export/").json()
        assert status["status"] == "ready", status
        download = client.get(status["download_url"])  # absolute URL; the test client accepts it
        assert download.status_code == 200 and download["Content-Type"] == "application/zip"
        archive = zipfile.ZipFile(io.BytesIO(b"".join(download.streaming_content)))
        return status, archive

    return _export


def _json(archive, name):
    return json.loads(archive.read(f"{name}.json"))


def test_export_contains_my_data_and_only_my_side_of_chats(make_user, client_for, create_post, image_file, export_for):
    me, friend = make_user("me"), make_user("friend")
    c, f = client_for(me), client_for(friend)
    media = c.post(f"{API}/media/", {"file": image_file()}, format="multipart").json()
    post = create_post(me, caption="sunset #travel", media_ids=[media["id"]], tags=[{"username": "friend"}])
    create_post(friend, caption="group shot", tags=[{"username": "me"}])
    c.post(f"{API}/posts/{post['id']}/comments/", {"body": "my comment"})
    f.post(f"{API}/users/me/follow/")
    conv = c.post(f"{API}/conversations/direct/", {"username": "friend"}).json()
    c.post(f"{API}/conversations/{conv['id']}/messages/", {"body": "hi from me"})
    f.post(f"{API}/conversations/{conv['id']}/messages/", {"body": "friend's private reply"})
    Device.objects.create(user=me, token="secret-push-token")
    ModerationAction.objects.create(
        kind="warn", target_user=me, reason="spam", note="Please don't spam", internal_note="staff-only remark"
    )

    status, archive = export_for(me)
    names = archive.namelist()
    assert "README.txt" in names and status["size_bytes"] > 0
    assert _json(archive, "account")["profile"]["email"] == "me@example.com"
    posts = _json(archive, "posts")
    assert posts["posts"][0]["caption"] == "sunset #travel" and posts["posts"][0]["hashtags"] == ["travel"]
    assert posts["comments"][0]["body"] == "my comment"
    assert posts["tags_added"][0]["user__username"] == "friend"
    assert len(posts["tagged_in"]) == 1 and posts["mentioned_in"] == []
    assert any(n.startswith(f"posts/{post['id']}/") for n in names)  # the photo itself
    assert _json(archive, "social")["followers"][0]["follower__username"] == "friend"
    chats = _json(archive, "messages")
    assert [m["body"] for m in chats["messages_you_sent"]] == ["hi from me"]
    assert sorted(chats["conversations"][0]["members"]) == ["friend", "me"]
    blob = b"".join(archive.read(n) for n in names)
    assert b"friend's private reply" not in blob  # other people's messages stay theirs
    assert b"staff-only remark" not in blob  # internal moderation notes never leave
    assert _json(archive, "activity_and_safety")["moderation_decisions"][0]["note"] == "Please don't spam"
    assert b"secret-push-token" not in blob  # device push tokens are credentials
    assert _json(archive, "account")["devices"][0]["platform"] == "android"


def test_export_needs_password_and_is_limited(make_user, client_for, export_for):
    me = make_user("me")
    c = client_for(me)
    assert c.post(f"{API}/me/export/", {"password": "wrong"}).status_code == 400
    assert c.get(f"{API}/me/export/").status_code == 204
    export_for(me)
    again = c.post(f"{API}/me/export/", PASSWORD)
    assert again.status_code == 429  # once a day
    assert me.security_events.filter(event_type="data_export_requested").count() == 1


def test_links_expire_and_archives_are_deleted(make_user, client_for, anon, export_for):
    me = make_user("me")
    status, _ = export_for(me)
    url = status["download_url"]
    with override_settings(DOWNLOAD_LINK_TTL_SECONDS=-1):
        assert anon.get(url).status_code == 404  # expired link
    assert anon.get(url.replace("/exports/", "/exports/x")).status_code == 404  # tampered
    DataExport.objects.update(expires_at=timezone.now() - timedelta(minutes=1))
    assert services.expire_old() == 1
    export = DataExport.objects.get()
    assert export.status == "expired" and not export.file
    assert client_for(me).get(f"{API}/me/export/").json()["download_url"] is None


def test_suspended_or_deleted_accounts_cant_download(make_user, client_for, anon, export_for):
    me = make_user("me")
    status, _ = export_for(me)
    me.is_active = False
    me.save(update_fields=["is_active"])
    assert anon.get(status["download_url"]).status_code == 404


def test_deleting_the_account_deletes_the_archive(make_user, client_for, export_for):
    me = make_user("me")
    export_for(me)
    export = DataExport.objects.get()
    storage, name = export.file.storage, export.file.name
    assert storage.exists(name)
    assert client_for(me).post(f"{API}/me/delete/", PASSWORD).status_code == 204
    assert not DataExport.objects.exists()
    assert not storage.exists(name)
