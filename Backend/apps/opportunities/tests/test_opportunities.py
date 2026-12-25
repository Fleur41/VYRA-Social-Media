from datetime import timedelta

import pytest
from django.utils import timezone

from apps.moderation.models import Report
from apps.notifications.models import Device
from apps.notifications.push.base import FakePushProvider
from apps.opportunities.models import Opportunity
from apps.opportunities.safety import scam_flags
from apps.opportunities.tasks import send_opportunity_reminders

pytestmark = pytest.mark.django_db
API = "/api/v1"


def _iso(dt):
    return dt.isoformat()


@pytest.fixture
def post_opp(client_for):
    def _post(user, expect=201, **fields):
        data = {
            "kind": "collaboration",
            "title": "Looking for a beat maker",
            "description": "Making an EP, want a producer to collaborate.",
            "topics": ["music"],
            **fields,
        }
        res = client_for(user).post(f"{API}/opportunities/", data, format="json")
        assert res.status_code == expect, res.content
        return res.json()

    return _post


def test_create_with_provenance_and_search(make_user, client_for, post_opp):
    organizer, viewer = make_user("organizer"), make_user("viewer")
    opp = post_opp(organizer, external_url="https://example.org/brief")
    assert opp["status"] == "open"
    assert opp["provenance"]["organizer"]["username"] == "organizer"
    assert opp["provenance"]["external_domain"] == "example.org"
    assert "Never pay to apply" in opp["safety_notice"]
    post_opp(
        organizer,
        kind="event",
        title="Photo walk",
        description="Saturday photo walk",
        location_type="in_person",
        location_text="Nairobi",
        timezone="Africa/Nairobi",
        starts_at=_iso(timezone.now() + timedelta(days=3)),
        topics=["photography"],
    )
    c = client_for(viewer)
    assert len(c.get(f"{API}/opportunities/").json()["results"]) == 2
    assert [o["title"] for o in c.get(f"{API}/opportunities/?kind=event").json()["results"]] == ["Photo walk"]
    assert len(c.get(f"{API}/opportunities/?topic=music").json()["results"]) == 1
    assert len(c.get(f"{API}/opportunities/?location_type=remote&q=beat").json()["results"]) == 1


def test_validation(make_user, post_opp):
    user = make_user()
    post_opp(user, expect=400, kind="event")  # events need a start time
    post_opp(user, expect=400, timezone="Mars/Olympus")
    post_opp(user, expect=400, external_url="http://insecure.example.com")
    post_opp(user, expect=400, location_type="in_person")  # needs a rough location
    post_opp(user, expect=400, compensation="$500")  # compensation requires is_paid
    post_opp(user, expect=400, kind="job")  # no job listings
    past = timezone.now() + timedelta(days=2)
    post_opp(user, expect=400, kind="event", starts_at=_iso(past), ends_at=_iso(past - timedelta(hours=1)))


def test_past_listings_are_hidden_by_default(make_user, client_for, post_opp):
    user = make_user()
    opp = post_opp(user, kind="event", starts_at=_iso(timezone.now() + timedelta(days=1)))
    Opportunity.objects.filter(pk=opp["id"]).update(starts_at=timezone.now() - timedelta(days=1))
    c = client_for(user)
    assert c.get(f"{API}/opportunities/").json()["results"] == []
    assert len(c.get(f"{API}/opportunities/?include_past=true").json()["results"]) == 1


def test_scam_listings_are_held_for_review(make_user, client_for, post_opp):
    scammer, viewer = make_user("scammer"), make_user("viewer")
    held = post_opp(
        scammer,
        kind="project",
        title="Easy remote work",
        description="Guaranteed income! Just pay a small registration fee via gift card.",
    )
    assert held["status"] == "under_review"
    assert sorted(Opportunity.objects.get(pk=held["id"]).review_flags) == [
        "guaranteed_income",
        "untraceable_payment",
        "upfront_fee",
    ]
    assert client_for(viewer).get(f"{API}/opportunities/{held['id']}/").status_code == 404
    assert client_for(scammer).get(f"{API}/me/opportunities/").json()["results"][0]["status"] == "under_review"
    # editing the trigger words out doesn't publish it, and it can't be reopened by the organizer
    s = client_for(scammer)
    res = s.patch(f"{API}/opportunities/{held['id']}/", {"description": "Fun remote work."}, format="json")
    assert res.json()["status"] == "under_review"
    assert s.post(f"{API}/opportunities/{held['id']}/reopen/").status_code == 409


def test_scam_check_patterns():
    assert scam_flags("Send us your bank details to get started") == ["credentials"]
    assert scam_flags("Payment by wire transfer only") == ["untraceable_payment"]
    assert scam_flags("Collaborate on a short film. Paid, $300 per day of shooting.") == []


def test_save_respond_and_organizer_view(make_user, client_for, post_opp):
    organizer, fan = make_user("organizer"), make_user("fan")
    opp = post_opp(organizer)
    f = client_for(fan)
    assert f.post(f"{API}/opportunities/{opp['id']}/save/", {"remind": True}).json()["viewer_saved"] is True
    saved = f.get(f"{API}/me/opportunities/saved/").json()["results"]
    assert saved[0]["remind"] is True and saved[0]["opportunity"]["viewer_saved"] is True
    res = f.post(f"{API}/opportunities/{opp['id']}/respond/", {"message": "I produce lo-fi, let's talk"})
    assert res.json()["viewer_responded"] is True and res.json()["response_count"] == 1
    f.post(f"{API}/opportunities/{opp['id']}/respond/", {"message": "again"})  # idempotent
    o = client_for(organizer)
    responses = o.get(f"{API}/opportunities/{opp['id']}/responses/").json()["results"]
    assert [(r["user"]["username"], r["message"]) for r in responses] == [("fan", "I produce lo-fi, let's talk")]
    assert f.get(f"{API}/opportunities/{opp['id']}/responses/").status_code == 404
    assert len(f.get(f"{API}/me/opportunities/responses/").json()["results"]) == 1
    assert f.delete(f"{API}/opportunities/{opp['id']}/respond/").json()["response_count"] == 0
    assert o.post(f"{API}/opportunities/{opp['id']}/respond/").status_code == 400  # own listing
    assert o.post(f"{API}/opportunities/{opp['id']}/close/").json()["status"] == "closed"
    assert f.post(f"{API}/opportunities/{opp['id']}/respond/").status_code == 409
    assert f.delete(f"{API}/opportunities/{opp['id']}/save/").json()["save_count"] == 0


def test_deadline_and_permissions(make_user, client_for, post_opp):
    organizer, other = make_user("organizer"), make_user("other")
    opp = post_opp(organizer, apply_by=_iso(timezone.now() + timedelta(days=1)))
    Opportunity.objects.filter(pk=opp["id"]).update(apply_by=timezone.now() - timedelta(minutes=1))
    c = client_for(other)
    assert c.post(f"{API}/opportunities/{opp['id']}/respond/").status_code == 409
    assert c.patch(f"{API}/opportunities/{opp['id']}/", {"title": "mine now"}, format="json").status_code == 403
    assert c.delete(f"{API}/opportunities/{opp['id']}/").status_code == 403


def test_private_community_listings_are_members_only(make_user, client_for, post_opp):
    owner, outsider = make_user("owner"), make_user("outsider")
    o = client_for(owner)
    o.post(f"{API}/communities/", {"slug": "secret-club", "name": "Secret", "visibility": "private"}, format="json")
    opp = post_opp(owner, community="secret-club")
    assert opp["provenance"]["community"]["slug"] == "secret-club"
    assert client_for(outsider).get(f"{API}/opportunities/{opp['id']}/").status_code == 404
    assert len(o.get(f"{API}/opportunities/?community=secret-club").json()["results"]) == 1
    post_opp(outsider, expect=403, community="secret-club")


def test_blocked_organizer_is_hidden(make_user, client_for, post_opp):
    from apps.social_graph.models import Block

    organizer, viewer = make_user("organizer"), make_user("viewer")
    opp = post_opp(organizer)
    Block.objects.create(blocker=viewer, blocked=organizer)
    assert client_for(viewer).get(f"{API}/opportunities/{opp['id']}/").status_code == 404


def test_opt_in_reminders_sent_once(make_user, client_for, post_opp):
    organizer, fan, quiet = make_user("organizer"), make_user("fan"), make_user("quiet")
    opp = post_opp(organizer, kind="event", starts_at=_iso(timezone.now() + timedelta(hours=5)))
    for user in (fan, quiet):
        Device.objects.create(user=user, token=f"tok-{user.username}")
    client_for(fan).post(f"{API}/opportunities/{opp['id']}/save/", {"remind": True})
    client_for(quiet).post(f"{API}/opportunities/{opp['id']}/save/", {"remind": False})
    FakePushProvider.outbox.clear()
    assert send_opportunity_reminders() == 1
    assert send_opportunity_reminders() == 0
    [(token, message)] = FakePushProvider.outbox
    assert token == "tok-fan" and message.title == "Starting soon" and message.body == "Looking for a beat maker"


def test_a_closed_listing_cannot_skip_the_scam_check(make_user, client_for, post_opp):
    scammer = make_user("scammer")
    opp = post_opp(scammer)
    s = client_for(scammer)
    url = f"{API}/opportunities/{opp['id']}/"
    s.post(f"{url}close/")
    res = s.patch(url, {"description": "Just pay a small registration fee."}, format="json")
    assert res.json()["status"] == "under_review"
    assert s.post(f"{url}reopen/").status_code == 409
    assert Report.objects.filter(opportunity_id=opp["id"]).count() == 1


def test_an_approved_listing_stays_up_when_only_its_date_changes(make_user, client_for, post_opp):
    organizer = make_user("organizer")
    opp = post_opp(organizer, description="There is no registration fee.")
    assert opp["status"] == "under_review"
    Opportunity.objects.filter(pk=opp["id"]).update(status=Opportunity.Status.OPEN)  # approved by staff
    Report.objects.all().delete()
    o = client_for(organizer)
    url = f"{API}/opportunities/{opp['id']}/"
    res = o.patch(url, {"apply_by": _iso(timezone.now() + timedelta(days=3))}, format="json")
    assert res.json()["status"] == "open"
    # New wording that matches is checked again, and does reach the staff queue.
    assert o.patch(url, {"title": "Pay a deposit"}, format="json").json()["status"] == "under_review"
    assert Report.objects.filter(opportunity_id=opp["id"]).count() == 1


def test_a_new_date_is_reminded_again_and_the_reminder_can_change(make_user, client_for, post_opp):
    organizer, fan = make_user("organizer"), make_user("fan")
    opp = post_opp(organizer, kind="event", starts_at=_iso(timezone.now() + timedelta(hours=5)))
    url = f"{API}/opportunities/{opp['id']}/"
    f, o = client_for(fan), client_for(organizer)
    assert f.post(f"{url}save/", {"remind": True}).json()["viewer_remind"] is True
    assert f.get(f"{API}/me/opportunities/saved/").json()["results"][0]["opportunity"]["viewer_remind"] is True
    assert send_opportunity_reminders() == 1
    o.patch(url, {"title": "Beat makers meet"}, format="json")
    assert send_opportunity_reminders() == 0
    o.patch(url, {"starts_at": _iso(timezone.now() + timedelta(hours=8))}, format="json")
    assert send_opportunity_reminders() == 1
    res = f.post(f"{url}save/", {"remind": False}).json()
    assert (res["viewer_saved"], res["viewer_remind"], res["save_count"]) == (True, False, 1)


def test_dates_can_be_taken_away(make_user, client_for, post_opp):
    organizer = make_user("organizer")
    start = timezone.now() + timedelta(days=2)
    opp = post_opp(organizer, starts_at=_iso(start), ends_at=_iso(start + timedelta(hours=2)))
    url = f"{API}/opportunities/{opp['id']}/"
    o = client_for(organizer)
    assert o.patch(url, {"ends_at": _iso(start - timedelta(hours=1))}, format="json").status_code == 400
    res = o.patch(url, {"starts_at": None, "ends_at": None}, format="json").json()
    assert (res["starts_at"], res["ends_at"]) == (None, None)
