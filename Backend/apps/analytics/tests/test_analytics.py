import datetime as dt

import pytest
from django.core.cache import cache
from django.core.management import call_command
from django.core.management.base import CommandError
from django.utils import timezone

from apps.analytics import counters, rollup
from apps.analytics.metrics import METRICS
from apps.analytics.models import DailyMetric
from apps.analytics.timeutil import today

pytestmark = pytest.mark.django_db
API = "/api/v1/analytics"


def value(metric, dimension="", day=None):
    row = DailyMetric.objects.filter(date=day or today(), metric=metric, dimension=dimension).first()
    return row.value if row else None


def test_the_table_has_no_way_to_point_at_a_person():
    columns = {f.name for f in DailyMetric._meta.get_fields()}
    assert columns == {"id", "date", "metric", "dimension", "value", "updated_at"}


def test_active_users_are_counted_once_a_day_per_person_and_platform(make_user, anon, client_for):
    me = make_user("dana")
    for platform in ("android", "android", "web"):
        res = anon.post(
            "/api/v1/auth/login/",
            {"login": "dana", "password": "Str0ng-pass-123"},
            format="json",
            HTTP_X_PLATFORM=platform,
        )
        assert res.status_code == 200
    refresh = res.json()["tokens"]["refresh"]
    assert anon.post("/api/v1/auth/token/refresh/", {"refresh": refresh}, format="json").status_code == 200
    client_for(make_user("other"))  # a session without a platform header counts as "other"

    counters.flush()
    assert value("active_users") == 2
    assert value("active_users", "android") == 1
    assert value("active_users", "web") == 1
    assert value("active_users", "other") == 1
    # The analytics markers don't contain the account id.
    keys = [k for k in cache._cache.keys() if ":analytics:" in k]
    assert any(":analytics:seen:" in k for k in keys)
    assert not any(str(me.pk) in k for k in keys)


def test_flushing_never_lowers_a_total():
    counters.count("translations")
    counters.count("translations")
    counters.flush()
    assert value("translations") == 2
    cache.clear()  # e.g. Redis restarted
    counters.count("translations")
    counters.flush()
    assert value("translations") == 2
    counters.flush()  # idempotent
    assert DailyMetric.objects.filter(metric="translations").count() == 1


def test_unknown_metrics_and_breakdowns_are_ignored_and_the_switch_turns_counting_off(settings):
    counters.count("nonsense")
    counters.count("visual_searches", "made-up")
    counters.flush()
    assert value("visual_searches") == 1 and value("visual_searches", "made-up") is None
    settings.ANALYTICS_ENABLED = False
    counters.count("translations")
    counters.mark_active(123, "android")
    counters.flush()
    assert value("translations") is None and value("active_users") is None


def test_feature_counters(make_user, client_for, image_file, django_capture_on_commit_callbacks):
    user = make_user("searcher")
    res = client_for(user).post("/api/v1/visual-search/", {"image": image_file()}, format="multipart")
    assert res.status_code == 200, res.content
    leaver = make_user("leaver")
    from apps.accounts.services import delete_account

    with django_capture_on_commit_callbacks(execute=True):
        delete_account(leaver)
    counters.flush()
    assert value("visual_searches") == 1 and value("visual_searches", "image") == 1
    assert value("account_deletions") == 1


def _yesterday(*objects):
    when = timezone.now() - dt.timedelta(days=1)
    for obj in objects:
        type(obj).objects.filter(pk=obj.pk).update(created_at=when)
    return when


def test_nightly_rollup_counts_yesterday_only_and_can_be_rerun(make_user, client_for, create_post):
    from apps.auri.models import AuriUsageDay
    from apps.posts.models import Post

    yesterday = today() - dt.timedelta(days=1)
    a, b = make_user("a"), make_user("b")
    type(a).objects.filter(pk__in=[a.pk, b.pk]).update(date_joined=timezone.now() - dt.timedelta(days=1))
    old = [Post.objects.get(pk=create_post(a, f"post {i}")["id"]) for i in range(3)]
    Post.objects.filter(pk=old[0].pk).update(kind="reel")
    _yesterday(*old)
    create_post(a, "today's post: not counted for yesterday")
    AuriUsageDay.objects.create(user=a, day=yesterday, requests=4, input_tokens=1000, output_tokens=250)
    AuriUsageDay.objects.create(user=b, day=yesterday, requests=1, input_tokens=10, output_tokens=5)

    rollup.run(yesterday)
    rollup.run(yesterday)  # rerunning overwrites, doesn't double
    assert value("signups", day=yesterday) == 2
    assert value("posts_created", day=yesterday) == 3
    assert value("posts_created", "reel", day=yesterday) == 1
    assert value("posts_created", "post", day=yesterday) == 2
    assert value("auri_requests", day=yesterday) == 5
    assert value("auri_tokens", "input", day=yesterday) == 1010
    assert value("auri_tokens", day=yesterday) == 1265
    assert value("messages_sent", day=yesterday) == 0


def test_rollup_covers_every_rollup_metric_and_nothing_else():
    computed = rollup.compute(today() - dt.timedelta(days=1))
    names = {name for name, _ in computed}
    assert names == {n for n, m in METRICS.items() if m.source == "rollup"}
    for name, metric in METRICS.items():
        if metric.source == "rollup":
            assert {d for n, d in computed if n == name} == {"", *metric.dimensions}


def test_rollup_command_takes_finished_days_only():
    yesterday = today() - dt.timedelta(days=1)
    call_command(
        "analytics_rollup", "--date", (yesterday - dt.timedelta(days=2)).isoformat(), "--until", str(yesterday)
    )
    assert DailyMetric.objects.filter(metric="signups").count() == 3
    with pytest.raises(CommandError):
        call_command("analytics_rollup", "--date", today().isoformat())


def test_api_is_staff_only_with_two_factor(make_user, client_for):
    staff = make_user("analyst")
    staff.is_staff = True
    staff.save(update_fields=["is_staff"])
    url = f"{API}/daily/?metrics=signups"
    assert client_for(make_user("member")).get(url).status_code == 403
    res = client_for(staff, mfa=False).get(url)
    assert res.status_code == 403 and res.json()["error"]["code"] == "two_factor_required"
    assert client_for(staff).get(url).status_code == 200
    assert client_for().get(url).status_code == 401
    metrics = client_for(staff).get(f"{API}/metrics/").json()
    assert {m["name"] for m in metrics} == set(METRICS)


def test_daily_series_lists_every_day_with_null_for_missing_ones(make_user, client_for):
    staff = make_user("analyst")
    staff.is_staff = True
    staff.save(update_fields=["is_staff"])
    c = client_for(staff)
    d = today() - dt.timedelta(days=3)
    DailyMetric.objects.create(date=d, metric="signups", value=7)
    DailyMetric.objects.create(date=d, metric="downloads", dimension="audio", value=2)

    res = c.get(f"{API}/daily/", {"metrics": "signups,downloads", "start": str(d), "end": str(today())})
    assert res.status_code == 200
    series = res.json()["series"]
    assert [s["metric"] for s in series] == ["signups", "downloads"]
    assert [p["value"] for p in series[0]["points"]] == [7, None, None, None]
    with_breakdown = c.get(f"{API}/daily/", {"metrics": "downloads", "start": str(d), "breakdown": "true"}).json()
    assert [s["dimension"] for s in with_breakdown["series"]] == ["", "media", "audio"]
    assert with_breakdown["series"][2]["points"][0]["value"] == 2
    # Default range: the last 30 days.
    assert len(c.get(f"{API}/daily/", {"metrics": "signups"}).json()["series"][0]["points"]) == 30

    assert c.get(f"{API}/daily/", {"metrics": "signups,nope"}).status_code == 400
    assert c.get(f"{API}/daily/", {"metrics": "signups", "start": "2020-01-01", "end": "2022-01-01"}).status_code == 400
    assert c.get(f"{API}/daily/", {"metrics": "signups", "start": str(today()), "end": str(d)}).status_code == 400
