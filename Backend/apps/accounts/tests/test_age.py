from datetime import date, timedelta

import pytest

pytestmark = pytest.mark.django_db
API = "/api/v1"


def years_ago(n, days=0):
    today = date.today()
    try:
        then = today.replace(year=today.year - n)
    except ValueError:  # 29 February
        then = today.replace(year=today.year - n, day=28)
    return then + timedelta(days=days)


def register(anon, username, birth_date):
    return anon.post(
        f"{API}/auth/register/",
        {
            "username": username,
            "email": f"{username}@example.com",
            "password": "Str0ng-pass-123",
            "birth_date": birth_date,
            "accept_terms": True,
        },
        format="json",
    )


def test_signup_needs_a_real_date_of_birth_and_minimum_age(anon):
    from apps.accounts.models import User

    assert register(anon, "nodate", None).status_code == 400
    too_young = register(anon, "kiddo", years_ago(13, days=1).isoformat())  # turns 13 tomorrow
    assert too_young.status_code == 400 and "at least 13" in str(too_young.json())
    assert register(anon, "future", (date.today() + timedelta(days=1)).isoformat()).status_code == 400
    assert not User.objects.exists()  # nothing stored for refused sign-ups
    ok = register(anon, "justthirteen", years_ago(13).isoformat())
    assert ok.status_code == 201
    me = ok.json()["user"]
    assert me["age_group"] == "teen" and me["is_private"] is True  # teens start private
    assert "birth_date" not in me  # never echoed back
    adult = register(anon, "grownup", years_ago(30).isoformat()).json()["user"]
    assert adult["age_group"] == "adult" and adult["is_private"] is False


def test_birth_date_is_never_public(make_user, client_for):
    make_user("teen", birth_date=years_ago(15))
    profile = client_for(make_user("viewer")).get(f"{API}/users/teen/").json()
    assert "birth_date" not in profile and "age_group" not in profile


def test_existing_accounts_can_add_a_birth_date_once(make_user, client_for):
    legacy = make_user("legacy")
    c = client_for(legacy)
    assert c.get(f"{API}/me/").json()["age_group"] == "unknown"
    assert c.patch(f"{API}/me/", {"birth_date": years_ago(10).isoformat()}).status_code == 400
    assert c.patch(f"{API}/me/", {"birth_date": years_ago(20).isoformat()}).json()["age_group"] == "adult"
    assert c.patch(f"{API}/me/", {"birth_date": years_ago(25).isoformat()}).status_code == 400  # once only


def test_teens_only_get_messages_from_people_they_follow(make_user, client_for):
    teen, stranger, friend = make_user("teen", birth_date=years_ago(15)), make_user("stranger"), make_user("friend")
    make_user("other")
    s = client_for(stranger)
    res = s.post(f"{API}/conversations/direct/", {"username": "teen"})
    assert res.status_code == 403
    assert s.post(f"{API}/conversations/group/", {"title": "hi", "usernames": ["teen", "other"]}).status_code == 403
    client_for(teen).post(f"{API}/users/friend/follow/")
    assert client_for(friend).post(f"{API}/conversations/direct/", {"username": "teen"}).status_code in (200, 201)


def test_live_and_auri_age_limits(make_user, client_for):
    young, older_teen, adult = (
        make_user("young", birth_date=years_ago(14)),
        make_user("older", birth_date=years_ago(16)),
        make_user("adult", birth_date=years_ago(30)),
    )
    assert client_for(young).post(f"{API}/lives/", {"title": "hi"}).status_code == 403
    assert client_for(older_teen).post(f"{API}/lives/", {"title": "hi"}).status_code == 201
    status = client_for(older_teen).get(f"{API}/auri/status/").json()
    assert status["age_restricted"] is True and status["enabled_for_you"] is False
    assert client_for(adult).get(f"{API}/auri/status/").json()["age_restricted"] is False
    session = client_for(older_teen).post(f"{API}/auri/sessions/", {}).json()
    # Last: AURI views run outside a request transaction, so DRF's error handler marks the
    # surrounding *test* transaction for rollback. No queries can follow in this test.
    res = client_for(older_teen).post(f"{API}/auri/sessions/{session['id']}/messages/", {"content": "hi"})
    assert res.status_code == 403 and res.json()["error"]["code"] == "auri_age_restricted"
