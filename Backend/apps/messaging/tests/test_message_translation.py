import pytest

from apps.translation.models import Translation

pytestmark = pytest.mark.django_db


def test_only_members_translate_and_unsend_drops_cache(make_user, client_for):
    a, b, snoop = make_user("a"), make_user("b"), make_user("snoop")
    conv = client_for(a).post("/api/v1/conversations/direct/", {"username": "b"}).json()
    msg = client_for(a).post(f"/api/v1/conversations/{conv['id']}/messages/", {"body": "Bonjour"}).json()
    payload = {"target_type": "message", "target_id": msg["id"], "target_language": "en"}

    assert client_for(snoop).post("/api/v1/translate/", payload).status_code == 404
    res = client_for(b).post("/api/v1/translate/", payload)  # b only has a pending request: still a member
    assert res.status_code == 200, res.content
    assert Translation.objects.filter(source_type="message").count() == 1

    client_for(a).post(f"/api/v1/messages/{msg['id']}/unsend/")
    assert not Translation.objects.filter(source_type="message").exists()
    assert client_for(b).post("/api/v1/translate/", payload).status_code == 404


def test_messages_are_never_auto_translated(make_user, client_for):
    a, b = make_user("a"), make_user("b")
    client_for(b).patch("/api/v1/me/settings/", {"auto_translate": True}, format="json")
    conv = client_for(a).post("/api/v1/conversations/direct/", {"username": "b"}).json()
    client_for(a).post(f"/api/v1/conversations/{conv['id']}/messages/", {"body": "Hola"})
    client_for(b).get(f"/api/v1/conversations/{conv['id']}/messages/")
    assert not Translation.objects.exists()
