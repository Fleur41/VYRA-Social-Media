import pytest

from apps.moderation.models import Report

pytestmark = pytest.mark.django_db


def test_report_post_comment_and_user(make_user, client_for, create_post):
    author, reporter = make_user("author"), make_user("reporter")
    post = create_post(author)
    comment = client_for(author).post(f"/api/v1/posts/{post['id']}/comments/", {"body": "spam"}).json()
    client = client_for(reporter)
    for target_type, target_id in (("post", post["id"]), ("comment", comment["id"]), ("user", "author")):
        res = client.post("/api/v1/reports/", {"target_type": target_type, "target_id": target_id, "reason": "spam"})
        assert res.status_code == 201, res.content
        assert res.json()["status"] == "open"
    assert Report.objects.filter(reported_user=author).count() == 3
    assert len(client.get("/api/v1/reports/").json()["results"]) == 3


def test_cannot_report_invisible_content(make_user, client_for, create_post):
    author, reporter = make_user("author", is_private=True), make_user("reporter")
    post = create_post(author)
    client = client_for(reporter)
    res = client.post("/api/v1/reports/", {"target_type": "post", "target_id": post["id"], "reason": "spam"})
    assert res.status_code == 400
    bad = client.post("/api/v1/reports/", {"target_type": "post", "target_id": "not-a-uuid", "reason": "spam"})
    assert bad.status_code == 400
