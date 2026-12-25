import pytest

from apps.communities.models import Community, ModLogEntry
from apps.notifications.models import Notification

pytestmark = pytest.mark.django_db
API = "/api/v1"


@pytest.fixture
def make_community(client_for):
    def _make(owner, slug="photo-club", **fields):
        data = {"slug": slug, "name": slug.replace("-", " ").title(), "topics": ["Photography", "#travel"], **fields}
        res = client_for(owner).post(f"{API}/communities/", data, format="json")
        assert res.status_code == 201, res.content
        return res.json()

    return _make


def test_create_and_discover(make_user, client_for, make_community):
    owner, other = make_user("owner"), make_user("other")
    data = make_community(owner)
    assert data["topics"] == ["photography", "travel"]
    assert data["viewer_membership"] == {"role": "owner", "status": "active"}
    assert data["member_count"] == 1
    client = client_for(other)
    assert client.get(f"{API}/communities/?topic=travel").json()["results"][0]["slug"] == "photo-club"
    assert client.get(f"{API}/communities/?q=photo").json()["results"][0]["viewer_membership"] is None
    assert client.get(f"{API}/communities/?topic=cooking").json()["results"] == []
    assert client.get(f"{API}/communities/?mine=true").json()["results"] == []
    dup = client.post(f"{API}/communities/", {"slug": "photo-club", "name": "x"}, format="json")
    assert dup.status_code == 400
    assert dup.json()["error"]["details"] == {"slug": ["That address is taken."]}
    bad = client.post(f"{API}/communities/", {"slug": "-Bad Slug", "name": "x"}, format="json")
    assert bad.status_code == 400


def test_public_join_post_comment_and_leave(make_user, client_for, make_community):
    owner, member, outsider = make_user("owner"), make_user("member"), make_user("outsider")
    make_community(owner)
    m = client_for(member)
    # outsiders can read a public community but can't post
    res = client_for(outsider).post(f"{API}/communities/photo-club/posts/", {"body": "hi"}, format="json")
    assert res.status_code == 403
    assert m.post(f"{API}/communities/photo-club/join/").json()["viewer_membership"]["status"] == "active"
    post = m.post(f"{API}/communities/photo-club/posts/", {"body": "First shot"}, format="json").json()
    assert client_for(outsider).get(f"{API}/communities/photo-club/posts/").json()["results"][0]["id"] == post["id"]
    res = m.post(f"{API}/community-posts/{post['id']}/comments/", {"body": "nice"}, format="json")
    assert res.status_code == 201
    assert m.get(f"{API}/community-posts/{post['id']}/").json()["comment_count"] == 1
    assert m.post(f"{API}/communities/photo-club/leave/").json()["member_count"] == 1
    assert client_for(owner).post(f"{API}/communities/photo-club/leave/").status_code == 409


def test_private_community_requests_and_privacy(make_user, client_for, make_community):
    owner, asker = make_user("owner"), make_user("asker")
    make_community(owner, "secret-garden", visibility="private")
    o, a = client_for(owner), client_for(asker)
    o.post(f"{API}/communities/secret-garden/posts/", {"body": "members only"}, format="json")
    assert a.get(f"{API}/communities/secret-garden/").status_code == 200  # findable
    assert a.get(f"{API}/communities/secret-garden/posts/").status_code == 403
    assert a.get(f"{API}/communities/secret-garden/members/").status_code == 403
    assert a.post(f"{API}/communities/secret-garden/join/").json()["viewer_membership"]["status"] == "pending"
    assert a.get(f"{API}/communities/secret-garden/requests/").status_code == 403
    pending = o.get(f"{API}/communities/secret-garden/requests/").json()["results"]
    assert [r["user"]["username"] for r in pending] == ["asker"]
    assert o.post(f"{API}/communities/secret-garden/requests/asker/approve/").status_code == 204
    assert len(a.get(f"{API}/communities/secret-garden/posts/").json()["results"]) == 1
    assert ModLogEntry.objects.filter(action="approve_member").exists()


def test_opening_a_private_community_admits_pending_requests(make_user, client_for, make_community):
    owner, asker = make_user("owner"), make_user("asker")
    make_community(owner, "secret-garden", visibility="private")
    client_for(asker).post(f"{API}/communities/secret-garden/join/")
    res = client_for(owner).patch(f"{API}/communities/secret-garden/", {"visibility": "public"}, format="json")
    assert res.json()["member_count"] == 2
    # The moderators' notification about the request goes too: there's nothing left to decide.
    assert not Notification.objects.filter(verb="community_join_request").exists()


def test_members_can_be_searched_and_narrowed_to_the_team(make_user, client_for, make_community):
    owner, mod, member = make_user("owner"), make_user("mod1"), make_user("zuri", display_name="Amani K")
    make_community(owner)
    for u in (mod, member):
        client_for(u).post(f"{API}/communities/photo-club/join/")
    client_for(owner).post(f"{API}/communities/photo-club/members/mod1/role/", {"role": "moderator"})

    def names(query):
        res = client_for(member).get(f"{API}/communities/photo-club/members/?{query}")
        return {m["user"]["username"] for m in res.json()["results"]}

    assert names("role=team") == {"owner", "mod1"}
    assert names("q=ZUR") == {"zuri"}
    assert names("q=amani") == {"zuri"}
    assert names("role=team&q=zuri") == set()


def test_roles_hierarchy(make_user, client_for, make_community):
    owner, admin, mod, member = (make_user(n) for n in ("owner", "admin1", "mod1", "member1"))
    make_community(owner)
    for u in (admin, mod, member):
        client_for(u).post(f"{API}/communities/photo-club/join/")
    o = client_for(owner)
    assert o.post(f"{API}/communities/photo-club/members/admin1/role/", {"role": "admin"}).status_code == 200
    a = client_for(admin)
    assert a.post(f"{API}/communities/photo-club/members/mod1/role/", {"role": "moderator"}).status_code == 200
    # admins can't create admins, moderators can't change roles, nobody can grant "owner"
    assert a.post(f"{API}/communities/photo-club/members/member1/role/", {"role": "admin"}).status_code == 403
    md = client_for(mod)
    assert md.post(f"{API}/communities/photo-club/members/member1/role/", {"role": "moderator"}).status_code == 403
    assert o.post(f"{API}/communities/photo-club/members/member1/role/", {"role": "owner"}).status_code == 400
    # moderators can remove members but not admins
    assert md.post(f"{API}/communities/photo-club/members/admin1/remove/").status_code == 403
    assert md.post(f"{API}/communities/photo-club/members/member1/remove/").status_code == 204
    admins = o.get(f"{API}/communities/photo-club/members/?role=admin").json()["results"]
    assert [m["user"]["username"] for m in admins] == ["admin1"]


def test_ban_blocks_rejoin_until_unbanned(make_user, client_for, make_community):
    owner, troll = make_user("owner"), make_user("troll")
    make_community(owner)
    t, o = client_for(troll), client_for(owner)
    t.post(f"{API}/communities/photo-club/join/")
    res = o.post(f"{API}/communities/photo-club/members/troll/remove/", {"ban": True, "reason": "spam"}, format="json")
    assert res.status_code == 204
    assert t.post(f"{API}/communities/photo-club/join/").status_code == 403
    assert t.get(f"{API}/communities/").json()["results"] == []  # banned communities drop out of discovery
    assert o.get(f"{API}/communities/photo-club/bans/").json()["results"][0]["ban_reason"] == "spam"
    assert o.delete(f"{API}/communities/photo-club/bans/troll/").status_code == 204
    assert t.post(f"{API}/communities/photo-club/join/").status_code == 200
    assert Community.objects.get(slug="photo-club").member_count == 2


def test_moderators_remove_restore_and_pin_posts(make_user, client_for, make_community):
    owner, member = make_user("owner"), make_user("member")
    make_community(owner)
    m, o = client_for(member), client_for(owner)
    m.post(f"{API}/communities/photo-club/join/")
    post = m.post(f"{API}/communities/photo-club/posts/", {"body": "buy followers here"}, format="json").json()
    assert m.post(f"{API}/community-posts/{post['id']}/remove/").status_code == 403
    assert m.post(f"{API}/community-posts/{post['id']}/pin/").status_code == 403
    assert o.post(f"{API}/community-posts/{post['id']}/pin/").json()["is_pinned"] is True
    assert len(m.get(f"{API}/communities/photo-club/posts/pinned/").json()) == 1
    removed = o.post(f"{API}/community-posts/{post['id']}/remove/", {"reason": "spam"}, format="json").json()
    assert removed["is_removed"] is True and removed["is_pinned"] is False
    assert m.get(f"{API}/community-posts/{post['id']}/").status_code == 404
    assert m.get(f"{API}/communities/photo-club/posts/").json()["results"] == []
    listed = o.get(f"{API}/communities/photo-club/posts/?include_removed=true").json()["results"]
    assert listed[0]["removal_reason"] == "spam"
    assert m.get(f"{API}/communities/photo-club/posts/?include_removed=true").status_code == 403
    assert o.post(f"{API}/community-posts/{post['id']}/restore/").json()["is_removed"] is False
    actions = [e["action"] for e in o.get(f"{API}/communities/photo-club/mod-log/").json()["results"]]
    assert actions[:3] == ["restore_post", "remove_post", "pin_post"]
    assert m.get(f"{API}/communities/photo-club/mod-log/").status_code == 403


def test_comment_removal_and_author_delete(make_user, client_for, make_community):
    owner, member = make_user("owner"), make_user("member")
    make_community(owner)
    m, o = client_for(member), client_for(owner)
    m.post(f"{API}/communities/photo-club/join/")
    post = o.post(f"{API}/communities/photo-club/posts/", {"body": "Weekly thread"}, format="json").json()
    c1 = m.post(f"{API}/community-posts/{post['id']}/comments/", {"body": "rude"}, format="json").json()
    c2 = m.post(f"{API}/community-posts/{post['id']}/comments/", {"body": "oops"}, format="json").json()
    assert o.delete(f"{API}/community-comments/{c2['id']}/").status_code == 403
    assert m.delete(f"{API}/community-comments/{c2['id']}/").status_code == 204
    assert o.post(f"{API}/community-comments/{c1['id']}/remove/", {"reason": "rude"}, format="json").status_code == 204
    assert m.get(f"{API}/community-posts/{post['id']}/comments/").json()["results"] == []
    assert m.get(f"{API}/community-posts/{post['id']}/").json()["comment_count"] == 0


def test_transfer_ownership_and_delete(make_user, client_for, make_community):
    owner, heir = make_user("owner"), make_user("heir")
    make_community(owner)
    client_for(heir).post(f"{API}/communities/photo-club/join/")
    o = client_for(owner)
    assert client_for(heir).delete(f"{API}/communities/photo-club/").status_code == 403  # members can't delete
    assert o.delete(f"{API}/communities/photo-club/").status_code == 204
    make_community(owner, "photo-club-2")
    client_for(heir).post(f"{API}/communities/photo-club-2/join/")
    res = o.post(f"{API}/communities/photo-club-2/transfer/", {"username": "heir"}, format="json")
    assert res.json()["viewer_membership"]["role"] == "admin"
    assert o.delete(f"{API}/communities/photo-club-2/").status_code == 403  # ...but not after handing it over
    assert client_for(heir).delete(f"{API}/communities/photo-club-2/").status_code == 204


def test_blocked_authors_are_hidden(make_user, client_for, make_community):
    from apps.social_graph.models import Block

    owner, member = make_user("owner"), make_user("member")
    make_community(owner)
    m = client_for(member)
    m.post(f"{API}/communities/photo-club/join/")
    m.post(f"{API}/communities/photo-club/posts/", {"body": "hello"}, format="json")
    Block.objects.create(blocker=owner, blocked=member)
    assert client_for(owner).get(f"{API}/communities/photo-club/posts/").json()["results"] == []


def test_moderators_list_only_removed_posts(make_user, client_for, make_community):
    owner, member = make_user("owner"), make_user("member1")
    make_community(owner)
    m, o = client_for(member), client_for(owner)
    m.post(f"{API}/communities/photo-club/join/")
    url = f"{API}/communities/photo-club/posts/"
    kept, gone = (m.post(url, {"body": b}, format="json").json()["id"] for b in ("Kept", "Gone"))
    o.post(f"{API}/community-posts/{gone}/remove/", {"reason": "spam"}, format="json")
    removed = o.get(f"{url}?removed=true").json()["results"]
    assert [(p["id"], p["is_removed"], p["removal_reason"]) for p in removed] == [(gone, True, "spam")]
    assert m.get(f"{url}?removed=true").status_code == 403
    o.post(f"{API}/community-posts/{gone}/restore/")
    assert o.get(f"{url}?removed=true").json()["results"] == []
    assert {p["id"] for p in m.get(url).json()["results"]} == {kept, gone}
