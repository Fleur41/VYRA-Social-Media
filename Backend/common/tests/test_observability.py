import pytest
from django.test import override_settings

from common.observability import scrub_event, scrub_span

pytestmark = pytest.mark.django_db


def test_readiness_checks_database_and_cache(anon):
    body = anon.get("/api/v1/health/ready/").json()
    assert body == {"status": "ok", "checks": {"database": "ok", "cache": "ok"}}


def test_metrics_are_off_by_default_and_need_the_token(anon):
    assert anon.get("/metrics").status_code == 404
    with override_settings(METRICS_ENABLED=True, METRICS_TOKEN="s3cret"):
        assert anon.get("/metrics").status_code == 404
        assert anon.get("/metrics", HTTP_AUTHORIZATION="Bearer wrong").status_code == 404
        anon.get("/api/v1/health/live/")
        res = anon.get("/metrics", HTTP_AUTHORIZATION="Bearer s3cret")
        assert res.status_code == 200
        text = res.content.decode()
        assert 'vyra_http_requests_total{method="GET",route="health-live",status="200"}' in text


def test_metrics_use_route_names_not_raw_paths(make_user, client_for):
    with override_settings(METRICS_ENABLED=True, METRICS_TOKEN="s3cret"):
        client_for(make_user("someone")).get("/api/v1/users/someone/")
        text = client_for(make_user("other")).get("/metrics", HTTP_AUTHORIZATION="Bearer s3cret").content.decode()
    assert "someone" not in text


def test_error_events_are_scrubbed():
    event = {
        "request": {
            "url": "https://api.vyra.app/api/v1/exports/abc.def.ghi/?x=1",
            "data": {"password": "hunter2"},
            "cookies": {"sessionid": "x"},
            "query_string": "token=abc",
        },
        "user": {"id": "42", "email": "a@b.c", "ip_address": "1.2.3.4"},
        "transaction": "/api/v1/downloads/signed-token/",
    }
    out = scrub_event(event, {})
    assert out["request"] == {"url": "https://api.vyra.app/api/v1/exports/[Filtered]/"}
    assert out["user"] == {"id": "42"}
    assert out["transaction"] == "/api/v1/downloads/[Filtered]/"


def test_spans_are_scrubbed():
    span = {
        "name": "GET /api/v1/exports/tok/",
        "attributes": {"url.full": "https://x/api/v1/downloads/tok?a=1", "url.query": "a=1", "http.method": "GET"},
    }
    out = scrub_span(span, {})
    assert out["name"] == "GET /api/v1/exports/[Filtered]/"
    assert out["attributes"] == {"url.full": "https://x/api/v1/downloads/[Filtered]", "http.method": "GET"}
