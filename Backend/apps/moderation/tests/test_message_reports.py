import pytest
from django.contrib.auth.models import Permission

from apps.messaging.models import Message
from apps.moderation.models import Report

pytestmark = pytest.mark.django_db
API = "/api/v1"


def chat(client_for, sender, recipient_name, body):
    c = client_for(sender)
    conv = c.post(f"{API}/conversations/direct/", {"username": recipient_name}).json()
    msg = c.post(f"{API}/conversations/{conv['id']}/messages/", {"body": body}, format="json").json()
    return conv, msg


def report(client, message_id):
    return client.post(
        f"{API}/reports/", {"target_type": "message", "target_id": message_id, "reason": "harassment"}, format="json"
    )


def test_only_the_recipient_can_report_a_message_and_only_it_is_kept(make_user, client_for):
    pest, me, outsider = make_user("pest"), make_user("me_user"), make_user("outsider")
    _, first = chat(client_for, pest, "me_user", "first harmless message")
    _, msg = chat(client_for, pest, "me_user", "nasty message")
    res = report(client_for(me), msg["id"])
    assert res.status_code == 201, res.content
    r = Report.objects.get()
    assert r.reported_user == pest and r.message_id is not None and r.content_snapshot == "nasty message"
    assert "harmless" not in r.content_snapshot  # nothing else from the chat
    assert report(client_for(outsider), msg["id"]).status_code == 400  # not in the chat
    assert report(client_for(pest), msg["id"]).status_code == 400  # not your own messages


def test_moderators_can_remove_a_reported_message_of_any_age(make_user, client_for):
    pest, me = make_user("pest"), make_user("me_user")
    staff = make_user("mod_staff")
    staff.user_permissions.add(Permission.objects.get(codename="review_report"))
    _, msg = chat(client_for, pest, "me_user", "nasty message")
    Message.objects.filter(pk=msg["id"]).update(created_at="2020-01-01T00:00:00Z")  # past the unsend window
    report(client_for(me), msg["id"])
    item = client_for(staff).get(f"{API}/moderation/queue/").json()["results"][0]
    res = client_for(staff).post(
        f"{API}/moderation/queue/{item['id']}/resolve/", {"decision": "remove_content"}, format="json"
    )
    assert res.status_code == 200, res.content
    m = Message.objects.get(pk=msg["id"])
    assert m.is_unsent and m.body == ""
    assert Report.objects.get().content_snapshot == "nasty message"  # evidence kept for appeals
