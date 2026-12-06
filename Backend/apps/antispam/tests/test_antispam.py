from datetime import timedelta

import pytest
from django.contrib.auth import get_user_model
from django.utils import timezone

from apps.antispam.models import BlockedTerm, SpamSignal
from apps.antispam.tasks import purge_spam_signals
from apps.interactions.models import Comment
from apps.moderation.models import Report

pytestmark = pytest.mark.django_db
API = "/api/v1"


def _age(user, hours=48):
    get_user_model().objects.filter(pk=user.pk).update(date_joined=timezone.now() - timedelta(hours=hours))


def _comment(client, post_id, body):
    return client.post(f"{API}/posts/{post_id}/comments/", {"body": body}, format="json")


def test_the_same_comment_again_and_again_is_stopped_and_rolled_back(make_user, client_for, create_post):
    author, spammer = make_user("author"), make_user("spammer")
    _age(spammer)
    post = create_post(author)
    c = client_for(spammer)
    for _ in range(3):
        assert _comment(c, post["id"], "Check   out my page for FREE followers").status_code == 201
    res = _comment(c, post["id"], "check out my page for free followers")  # spacing and case don't help
    assert res.status_code == 400 and res.json()["error"]["code"] == "looks_like_spam"
    assert Comment.objects.count() == 3
    signal = SpamSignal.objects.get()
    assert (signal.user, signal.surface, signal.rule) == (spammer, "comment", "repeated")
    # Short replies like "thanks!" may repeat freely.
    for _ in range(5):
        assert _comment(c, post["id"], "thanks!").status_code == 201


def test_links_and_mentions(make_user, client_for, create_post, settings):
    author, newbie, regular = make_user("author"), make_user("newbie"), make_user("regular")
    _age(regular)
    post = create_post(author)
    many_links = "a https://a.example b https://b.example c https://c.example d https://d.example"
    res = _comment(client_for(regular), post["id"], many_links)
    assert res.status_code == 400 and SpamSignal.objects.filter(rule="too_many_links").exists()

    mentions = " ".join(f"@user{i:03d}" for i in range(settings.ANTISPAM_MAX_MENTIONS + 1))
    assert _comment(client_for(regular), post["id"], mentions).status_code == 400

    # A brand-new account can share a few links an hour, then has to wait.
    c = client_for(newbie)
    for i in range(settings.ANTISPAM_NEW_ACCOUNT_LINKS_PER_HOUR):
        assert _comment(c, post["id"], f"see https://site{i}.example/page").status_code == 201
    res = _comment(c, post["id"], "and https://one-more.example")
    assert res.status_code == 400 and SpamSignal.objects.filter(user=newbie, rule="new_account_links").exists()
    assert _comment(c, post["id"], "no link this time").status_code == 201


def test_blocked_terms_apply_everywhere_people_write(make_user, client_for, create_post):
    from apps.antispam.checks import forget_blocked_terms

    BlockedTerm.objects.create(term="Crypto-Doubler.biz")
    forget_blocked_terms()
    author = make_user("author")
    make_user("friend")
    _age(author)
    c = client_for(author)
    res = c.post(f"{API}/posts/", {"caption": "Join crypto-doubler.biz now"}, format="json")
    assert res.status_code == 400 and res.json()["error"]["code"] == "looks_like_spam"
    assert c.post(f"{API}/posts/", {"caption": "crypto talk"}, format="json").status_code == 201  # whole term only

    chat = c.post(f"{API}/conversations/direct/", {"username": "friend"}, format="json")
    assert chat.status_code in (200, 201), chat.content
    res = c.post(
        f"{API}/conversations/{chat.json()['id']}/messages/", {"body": "try CRYPTO-DOUBLER.BIZ"}, format="json"
    )
    assert res.status_code == 400 and res.json()["error"]["code"] == "looks_like_spam"
    assert SpamSignal.objects.filter(surface="message").exists()


def test_repeat_offenders_are_reported_to_moderators_once(make_user, client_for, create_post, settings):
    settings.ANTISPAM_STRIKES_TO_REPORT = 3
    author, spammer = make_user("author"), make_user("spammer")
    _age(spammer)
    post = create_post(author)
    c = client_for(spammer)
    links = "x https://a.example https://b.example https://c.example https://d.example"
    for _ in range(5):
        assert _comment(c, post["id"], links).status_code == 400
    report = Report.objects.get()
    assert report.is_automatic and report.reason == "spam" and report.reported_user == spammer
    assert "Automatic" in report.details


def test_staff_are_exempt_and_the_switch_turns_it_off(make_user, client_for, create_post, settings):
    author, staff = make_user("author"), make_user("staffer")
    staff.is_staff = True
    staff.save()
    post = create_post(author)
    links = "x https://a.example https://b.example https://c.example https://d.example"
    assert _comment(client_for(staff), post["id"], links).status_code == 201
    settings.ANTISPAM_ENABLED = False
    assert _comment(client_for(make_user("anyone")), post["id"], links).status_code == 201


def test_old_signals_are_purged(make_user):
    user = make_user()
    old = SpamSignal.objects.create(user=user, surface="comment", rule="repeated")
    SpamSignal.objects.filter(pk=old.pk).update(created_at=timezone.now() - timedelta(days=91))
    SpamSignal.objects.create(user=user, surface="comment", rule="repeated")
    assert purge_spam_signals() == 1 and SpamSignal.objects.count() == 1
