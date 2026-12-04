from datetime import timedelta

import pytest
from django.core import mail
from django.utils import timezone
from PIL import Image

from apps.support.models import ProblemReport
from apps.support.services import close
from apps.support.tasks import purge_closed_problem_reports

pytestmark = pytest.mark.django_db
API = "/api/v1"


def test_report_a_problem_with_a_screenshot(make_user, client_for, image_file, django_capture_on_commit_callbacks):
    me = make_user("me_user")
    c = client_for(me)
    with django_capture_on_commit_callbacks(execute=True):
        res = c.post(
            f"{API}/support/problems/",
            {
                "category": "bug",
                "description": "The feed freezes when I scroll fast.",
                "app_version": "1.4.0",
                "device_model": "Pixel 8",
                "screenshot": image_file(exif_gps=True),
            },
            format="multipart",
        )
    assert res.status_code == 201, res.content
    assert res.json()["status"] == "open" and res.json()["screenshot_url"]
    report = ProblemReport.objects.get()
    with Image.open(report.screenshot) as img:
        assert not img.getexif()  # location and camera details removed
    assert len(mail.outbox) == 1 and "freezes" not in mail.outbox[0].body  # details stay in the admin
    assert [r["id"] for r in c.get(f"{API}/me/problems/").json()["results"]] == [str(report.pk)]
    assert client_for(make_user("other")).get(f"{API}/me/problems/").json()["results"] == []


def test_problem_reports_validate_and_closed_ones_expire(make_user, client_for, settings):
    me = make_user("me_user")
    c = client_for(me)
    assert c.post(f"{API}/support/problems/", {"category": "bug", "description": "short"}).status_code == 400
    res = c.post(f"{API}/support/problems/", {"category": "account", "description": "Can't change my username."})
    assert res.status_code == 201
    report = ProblemReport.objects.get()
    close(report, reply="Fixed in 1.4.1.")
    assert c.get(f"{API}/me/problems/").json()["results"][0]["reply"] == "Fixed in 1.4.1."
    settings.SUPPORT_RETENTION_DAYS = 365
    ProblemReport.objects.update(closed_at=timezone.now() - timedelta(days=366))
    assert purge_closed_problem_reports() == 1
