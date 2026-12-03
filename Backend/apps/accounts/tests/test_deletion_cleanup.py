"""Deleting an account must leave everyone else's data consistent."""

import pytest

from apps.communities.models import Community, ModLogEntry
from apps.interactions.models import Comment
from apps.live.models import LiveSession
from apps.opportunities.models import Opportunity
from apps.posts.models import Post

pytestmark = pytest.mark.django_db
API = "/api/v1"
PASSWORD = {"password": "Str0ng-pass-123"}


def test_counters_on_other_peoples_content_are_repaired(make_user, client_for, create_post):
    author, leaver = make_user("author"), make_user("leaver")
    a, lv = client_for(author), client_for(leaver)
    post = create_post(author)
    mine = a.post(f"{API}/posts/{post['id']}/comments/", {"body": "first!"}).json()
    lv.post(f"{API}/posts/{post['id']}/like/")
    lv.post(f"{API}/posts/{post['id']}/comments/", {"body": "nice"})
    lv.post(f"{API}/posts/{post['id']}/comments/", {"body": "reply", "parent_id": mine["id"]})
    lv.post(f"{API}/posts/{post['id']}/repost/")
    before = Post.objects.get(pk=post["id"])
    assert (before.like_count, before.comment_count, before.repost_count) == (1, 3, 1)

    assert lv.post(f"{API}/me/delete/", PASSWORD).status_code == 204
    after = Post.objects.get(pk=post["id"])
    assert (after.like_count, after.comment_count, after.repost_count) == (0, 1, 0)
    assert Comment.objects.get(pk=mine["id"]).reply_count == 0


def test_community_ownership_passes_to_the_most_senior_member(make_user, client_for):
    owner, member, mod = make_user("owner"), make_user("member"), make_user("mod")
    o = client_for(owner)
    o.post(f"{API}/communities/", {"slug": "book-club", "name": "Books"}, format="json")
    o.post(f"{API}/communities/", {"slug": "solo-club", "name": "Solo"}, format="json")
    client_for(member).post(f"{API}/communities/book-club/join/")
    client_for(mod).post(f"{API}/communities/book-club/join/")
    o.post(f"{API}/communities/book-club/members/mod/role/", {"role": "moderator"})

    assert o.post(f"{API}/me/delete/", PASSWORD).status_code == 204
    club = client_for(mod).get(f"{API}/communities/book-club/").json()
    assert club["viewer_membership"]["role"] == "owner"  # moderators outrank longer-standing members
    assert club["member_count"] == 2
    assert ModLogEntry.objects.filter(action="transfer_ownership", target_user=mod).exists()
    assert not Community.objects.filter(slug="solo-club").exists()  # nobody left to run it


def test_opportunity_and_live_counters_are_repaired(make_user, client_for):
    host, leaver = make_user("host"), make_user("leaver")
    h, lv = client_for(host), client_for(leaver)
    opp = h.post(
        f"{API}/opportunities/", {"kind": "collaboration", "title": "Collab", "description": "Let's make music"}
    ).json()
    lv.post(f"{API}/opportunities/{opp['id']}/save/")
    lv.post(f"{API}/opportunities/{opp['id']}/respond/", {"message": "me!"})
    live = h.post(f"{API}/lives/", {"title": "Jam"}).json()
    h.post(f"{API}/lives/{live['id']}/start/")
    lv.post(f"{API}/lives/{live['id']}/join/")

    assert lv.post(f"{API}/me/delete/", PASSWORD).status_code == 204
    o = Opportunity.objects.get(pk=opp["id"])
    assert (o.save_count, o.response_count) == (0, 0)
    assert LiveSession.objects.get(pk=live["id"]).viewer_count == 0
