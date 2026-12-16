import pytest

from apps.notifications.models import Notification

pytestmark = pytest.mark.django_db


def _comment(client_for, user, post, body="Nice one"):
    return client_for(user).post(f"/api/v1/posts/{post['id']}/comments/", {"body": body}).json()


def test_comment_like_is_idempotent_counts_and_notifies(make_user, client_for, create_post):
    author, commenter, fan = make_user("author"), make_user("commenter"), make_user("fan")
    post = create_post(author)
    comment = _comment(client_for, commenter, post)
    assert comment["like_count"] == 0 and comment["viewer_has_liked"] is False
    url = f"/api/v1/comments/{comment['id']}/like/"
    client = client_for(fan)

    assert client.post(url).json() == {"liked": True, "like_count": 1}
    assert client.post(url).json() == {"liked": True, "like_count": 1}
    listed = client.get(f"/api/v1/posts/{post['id']}/comments/").json()["results"][0]
    assert listed["like_count"] == 1 and listed["viewer_has_liked"] is True
    # Others see the count, not their own heart.
    other = client_for(author).get(f"/api/v1/posts/{post['id']}/comments/").json()["results"][0]
    assert other["like_count"] == 1 and other["viewer_has_liked"] is False
    assert Notification.objects.filter(recipient=commenter, actor=fan, verb="comment_like").count() == 1

    assert client.delete(url).json() == {"liked": False, "like_count": 0}
    assert client.delete(url).json() == {"liked": False, "like_count": 0}
    assert not Notification.objects.filter(verb="comment_like").exists()


def test_liking_your_own_comment_tells_nobody(make_user, client_for, create_post):
    author = make_user("author")
    post = create_post(author)
    comment = _comment(client_for, author, post)
    assert client_for(author).post(f"/api/v1/comments/{comment['id']}/like/").json()["like_count"] == 1
    assert not Notification.objects.filter(verb="comment_like").exists()


def test_comment_like_notification_follows_the_likes_setting(make_user, client_for, create_post):
    author, fan = make_user("author"), make_user("fan")
    author.settings.notify_likes = False
    author.settings.save()
    post = create_post(author)
    comment = _comment(client_for, author, post)
    client_for(fan).post(f"/api/v1/comments/{comment['id']}/like/")
    assert not Notification.objects.filter(verb="comment_like").exists()


def test_cannot_like_a_comment_you_cannot_see(make_user, client_for, create_post):
    author, outsider = make_user("author", is_private=True), make_user("outsider")
    post = create_post(author)
    comment = _comment(client_for, author, post)
    assert client_for(outsider).post(f"/api/v1/comments/{comment['id']}/like/").status_code == 404


def test_deleting_an_account_takes_its_comment_likes_off_the_count(make_user, client_for, create_post):
    from apps.accounts.services import delete_account

    author, fan = make_user("author"), make_user("fan")
    post = create_post(author)
    comment = _comment(client_for, author, post)
    client_for(fan).post(f"/api/v1/comments/{comment['id']}/like/")
    delete_account(fan)
    listed = client_for(author).get(f"/api/v1/posts/{post['id']}/comments/").json()["results"][0]
    assert listed["like_count"] == 0
