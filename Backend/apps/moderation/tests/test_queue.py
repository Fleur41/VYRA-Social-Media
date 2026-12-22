from datetime import timedelta

import pytest
from django.contrib.auth.models import Permission
from django.utils import timezone

from apps.auri.models import AuriMessage, AuriSession
from apps.moderation import services
from apps.moderation.models import ModerationAction, Report

pytestmark = pytest.mark.django_db
API = "/api/v1"


@pytest.fixture
def moderators(make_user):
    """Two moderators (appeals must be reviewed by someone else): one staff, one with the permission."""
    staff = make_user("mod_staff")
    staff.is_staff = True
    staff.save(update_fields=["is_staff"])
    delegate = make_user("mod_delegate")
    delegate.user_permissions.add(Permission.objects.get(codename="review_report"))
    return staff, delegate


def report(client, target_type, target_id, reason="spam", **extra):
    res = client.post(
        f"{API}/reports/",
        {"target_type": target_type, "target_id": target_id, "reason": reason, **extra},
        format="json",
    )
    assert res.status_code == 201, res.content
    return res.json()


def resolve(client, report_id, decision, **extra):
    res = client.post(f"{API}/moderation/queue/{report_id}/resolve/", {"decision": decision, **extra}, format="json")
    assert res.status_code == 200, res.content
    return res.json()


def test_queue_is_staff_only(make_user, client_for, moderators):
    assert client_for(make_user()).get(f"{API}/moderation/queue/").status_code == 403
    for mod in moderators:
        assert client_for(mod).get(f"{API}/moderation/queue/").status_code == 200


def test_reports_snapshot_dedupe_and_group_resolution(make_user, client_for, create_post, moderators):
    author, r1, r2 = make_user("author"), make_user("r1"), make_user("r2")
    post = create_post(author, caption="buy cheap followers")
    first = report(client_for(r1), "post", post["id"])
    again = report(client_for(r1), "post", post["id"], reason="scam")
    assert again["id"] == first["id"]  # reporting twice doesn't pile up
    report(client_for(r2), "post", post["id"])
    staff = client_for(moderators[0])
    queue = staff.get(f"{API}/moderation/queue/").json()["results"]
    assert len(queue) == 2
    item = queue[0]
    assert item["content_snapshot"] == "buy cheap followers"
    assert item["open_reports_on_target"] == 2 and item["reported_user"]["username"] == "author"
    assert "reporter" not in item  # reporters stay anonymous to the queue
    claimed = staff.post(f"{API}/moderation/queue/{item['id']}/claim/").json()
    assert claimed["status"] == "reviewing" and claimed["assigned_to"]["username"] == "mod_staff"
    resolve(staff, item["id"], "dismiss")
    assert staff.get(f"{API}/moderation/queue/").json()["results"] == []  # both resolved together
    assert set(Report.objects.values_list("status", flat=True)) == {"dismissed"}
    assert staff.post(f"{API}/moderation/queue/{item['id']}/resolve/", {"decision": "warn"}).status_code == 409


def test_remove_post_appeal_and_overturn(make_user, client_for, create_post, moderators):
    author, reporter = make_user("author"), make_user("reporter")
    staff, delegate = (client_for(m) for m in moderators)
    post = create_post(author, caption="questionable")
    rid = report(client_for(reporter), "post", post["id"], reason="harassment")["id"]
    result = resolve(staff, rid, "remove_content", note="This broke the harassment rules.", internal_note="2nd strike")
    assert result["action"]["kind"] == "remove_content"
    a = client_for(author)
    assert a.get(f"{API}/posts/{post['id']}/").status_code == 404  # hidden from the author too
    assert client_for(reporter).get(f"{API}/posts/{post['id']}/").status_code == 404
    assert a.get(f"{API}/me/").json()["posts_count"] == 0

    [mine] = a.get(f"{API}/me/moderation/").json()["results"]
    assert mine["note"] == "This broke the harassment rules." and mine["content"] == "questionable"
    assert mine["can_appeal"] is True and "internal_note" not in mine
    res = a.post(f"{API}/me/moderation/{mine['id']}/appeal/", {"message": "It was a joke between friends."})
    assert res.status_code == 201
    assert a.post(f"{API}/me/moderation/{mine['id']}/appeal/", {"message": "again"}).status_code == 409
    assert client_for(reporter).post(f"{API}/me/moderation/{mine['id']}/appeal/", {"message": "x"}).status_code == 404

    [appeal] = staff.get(f"{API}/moderation/appeals/").json()["results"]
    assert appeal["internal_note"] == "2nd strike"
    # the moderator who decided can't review the appeal
    assert staff.post(f"{API}/moderation/appeals/{appeal['id']}/decide/", {"decision": "overturn"}).status_code == 403
    decided = delegate.post(f"{API}/moderation/appeals/{appeal['id']}/decide/", {"decision": "overturn", "note": "Ok"})
    assert decided.json()["status"] == "overturned"
    assert a.get(f"{API}/posts/{post['id']}/").status_code == 200
    mine = a.get(f"{API}/me/moderation/").json()["results"][0]
    assert mine["reversed_at"] and mine["appeal"]["status"] == "overturned" and mine["can_appeal"] is False


def test_comment_removal_updates_counts(make_user, client_for, create_post, moderators):
    author, troll = make_user("author"), make_user("troll")
    post = create_post(author)
    comment = client_for(troll).post(f"{API}/posts/{post['id']}/comments/", {"body": "ugly"}).json()
    rid = report(client_for(author), "comment", comment["id"], reason="harassment")["id"]
    resolve(client_for(moderators[0]), rid, "remove_content")
    a = client_for(author)
    assert a.get(f"{API}/posts/{post['id']}/comments/").json()["results"] == []
    assert a.get(f"{API}/posts/{post['id']}/").json()["comment_count"] == 0


def test_suspension_signs_out_blocks_login_and_can_be_appealed(make_user, client_for, anon, moderators):
    troll, victim = make_user("troll"), make_user("victim")
    old_session = client_for(troll)
    rid = report(client_for(victim), "user", "troll", reason="harassment")["id"]
    staff = client_for(moderators[0])
    result = resolve(staff, rid, "suspend", suspend_days=7, note="Repeated harassment.")
    assert result["action"]["kind"] == "suspend" and result["report"]["reported_user"]["is_active"] is False
    assert old_session.get(f"{API}/me/").status_code == 401  # every device signed out at once

    creds = {"login": "troll", "password": "Str0ng-pass-123"}
    login = anon.post(f"{API}/auth/login/", creds, format="json")
    assert login.status_code == 403 and login.json()["error"]["code"] == "account_suspended"
    bad = anon.post(f"{API}/auth/login/", {**creds, "password": "wrong-pass-999"}, format="json")
    assert bad.status_code == 400  # without the password, nothing is revealed
    assert anon.post(f"{API}/moderation/suspension/", {**creds, "password": "nope-nope-1"}).status_code == 404
    status = anon.post(f"{API}/moderation/suspension/", creds, format="json").json()
    assert status["suspended"] is True and status["action"]["note"] == "Repeated harassment."
    res = anon.post(f"{API}/moderation/suspension/appeal/", {**creds, "message": "Please reconsider"}, format="json")
    assert res.status_code == 201 and res.json()["status"] == "open"

    # the refused sign-in's token does the same without the password, and nothing else
    token = login.json()["error"]["details"]["suspension_token"]
    status = anon.post(f"{API}/moderation/suspension/", {"token": token}, format="json").json()
    assert status["action"]["appeal"]["status"] == "open" and status["action"]["can_appeal"] is False
    again = anon.post(f"{API}/moderation/suspension/appeal/", {"token": token, "message": "x"}, format="json")
    assert again.status_code == 409
    assert anon.post(f"{API}/moderation/suspension/", {"token": token + "x"}, format="json").status_code == 404
    assert anon.post(f"{API}/moderation/suspension/", {"login": "troll"}, format="json").status_code == 400

    # suspensions end on their own
    ModerationAction.objects.update(expires_at=timezone.now() - timedelta(minutes=1))
    assert services.lift_expired_suspensions() == 1
    assert anon.post(f"{API}/auth/login/", creds, format="json").status_code == 200


def test_a_suspension_token_expires(make_user, anon, monkeypatch):
    user = make_user("troll")
    action = ModerationAction.objects.create(kind="suspend", target_user=user, reason="spam")
    services._suspend(user)
    _, details = services.suspension_refusal(user, action)
    assert services.suspended_account_by_token(details["suspension_token"]) == (user, action)
    # once the suspension is over it shows nothing
    services.reverse(user, action)
    assert services.suspended_account_by_token(details["suspension_token"]) == (None, None)
    user.is_active = False
    user.save(update_fields=["is_active"])
    ModerationAction.objects.update(reversed_at=None)
    monkeypatch.setattr(services, "SUSPENSION_TOKEN_SECONDS", -1)
    assert services.suspended_account_by_token(details["suspension_token"]) == (None, None)


def test_staff_accounts_cant_be_suspended_from_the_queue(make_user, client_for, moderators):
    reporter = make_user("reporter")
    rid = report(client_for(reporter), "user", "mod_delegate")["id"]
    staff_target = moderators[1]
    staff_target.is_staff = True
    staff_target.save(update_fields=["is_staff"])
    res = client_for(moderators[0]).post(f"{API}/moderation/queue/{rid}/resolve/", {"decision": "suspend"})
    assert res.status_code == 403


def test_reported_auri_reply_reaches_the_queue(make_user, client_for, moderators):
    user = make_user("asker")
    session = AuriSession.objects.create(user=user)
    AuriMessage.objects.create(session=session, role=AuriMessage.Role.USER, content="my private question")
    reply = AuriMessage.objects.create(session=session, role=AuriMessage.Role.ASSISTANT, content="a harmful answer")
    res = client_for(user).post(
        f"{API}/auri/messages/{reply.pk}/feedback/", {"rating": "report", "note": "dangerous"}, format="json"
    )
    assert res.status_code == 204, res.content
    staff = client_for(moderators[0])
    [item] = staff.get(f"{API}/moderation/queue/?target_type=auri_message").json()["results"]
    assert item["reason"] == "harmful_ai" and item["details"] == "dangerous"
    assert item["content_snapshot"] == "a harmful answer"  # only AURI's reply, never the user's prompt
    assert item["reported_user"] is None
    assert staff.post(f"{API}/moderation/queue/{item['id']}/resolve/", {"decision": "warn"}).status_code == 400
    assert resolve(staff, item["id"], "confirm")["report"]["status"] == "actioned"
    # people can only report their own AURI replies
    other = client_for(make_user("other"))
    bad = other.post(f"{API}/reports/", {"target_type": "auri_message", "target_id": str(reply.pk), "reason": "other"})
    assert bad.status_code == 400


def test_held_opportunity_is_queued_and_dismissal_publishes_it(make_user, client_for, moderators):
    organizer, viewer = make_user("organizer"), make_user("viewer")
    opp = (
        client_for(organizer)
        .post(
            f"{API}/opportunities/",
            {"kind": "project", "title": "Remote gig", "description": "Pay a small registration fee to start."},
            format="json",
        )
        .json()
    )
    assert opp["status"] == "under_review"
    staff = client_for(moderators[0])
    [item] = staff.get(f"{API}/moderation/queue/?target_type=opportunity").json()["results"]
    assert item["is_automatic"] is True and item["reason"] == "scam" and "upfront_fee" in item["details"]
    resolve(staff, item["id"], "dismiss")
    assert client_for(viewer).get(f"{API}/opportunities/{opp['id']}/").json()["status"] == "open"


def test_community_post_live_and_opportunity_reports(make_user, client_for, moderators):
    owner, reporter = make_user("owner"), make_user("reporter")
    o, r = client_for(owner), client_for(reporter)
    o.post(f"{API}/communities/", {"slug": "fan-club", "name": "Fans"}, format="json")
    cpost = o.post(f"{API}/communities/fan-club/posts/", {"body": "spam link"}, format="json").json()
    live = o.post(f"{API}/lives/", {"title": "Live now"}, format="json").json()
    o.post(f"{API}/lives/{live['id']}/start/")
    opp = o.post(
        f"{API}/opportunities/",
        {"kind": "collaboration", "title": "Collab", "description": "Let's work"},
        format="json",
    ).json()
    staff = client_for(moderators[0])

    rid = report(r, "community_post", cpost["id"])["id"]
    resolve(staff, rid, "remove_content")
    assert r.get(f"{API}/community-posts/{cpost['id']}/").status_code == 404

    rid = report(r, "live", live["id"], reason="violence")["id"]
    assert resolve(staff, rid, "end_live")["action"]["kind"] == "end_live"
    ended = o.get(f"{API}/lives/{live['id']}/").json()
    assert ended["status"] == "ended" and ended["end_reason"] == "moderator"

    rid = report(r, "opportunity", opp["id"], reason="scam")["id"]
    resolve(staff, rid, "remove_content")
    assert r.get(f"{API}/opportunities/{opp['id']}/").status_code == 404
    mine = o.get(f"{API}/opportunities/{opp['id']}/").json()
    assert mine["status"] == "removed" and mine["removal_reason"] == "Removed by VYRA moderators."

    rid = report(r, "community", o.get(f"{API}/communities/fan-club/").json()["id"])["id"]
    resolve(staff, rid, "remove_content")
    assert r.get(f"{API}/communities/fan-club/").status_code == 404


def test_snapshots_are_cleared_after_retention(make_user, client_for, create_post, moderators):
    author, reporter = make_user("author"), make_user("reporter")
    post = create_post(author, caption="evidence")
    rid = report(client_for(reporter), "post", post["id"])["id"]
    resolve(client_for(moderators[0]), rid, "dismiss")
    assert services.purge_old_snapshots() == 0
    Report.objects.update(resolved_at=timezone.now() - timedelta(days=91))
    assert services.purge_old_snapshots() == 1 and Report.objects.get().content_snapshot == ""
