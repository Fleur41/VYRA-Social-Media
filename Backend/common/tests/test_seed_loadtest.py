import pytest
from django.core.management import CommandError, call_command
from django.test import override_settings

from apps.accounts.models import User
from apps.posts.models import Post

pytestmark = pytest.mark.django_db


def test_refuses_without_debug_or_staging_flag(monkeypatch):
    monkeypatch.setenv("LOADTEST_PASSWORD", "Load-test-pass-2026")
    with override_settings(DEBUG=False), pytest.raises(CommandError, match="DEBUG off"):
        call_command("seed_loadtest", users=2)
    assert not User.objects.exists()


def test_seeds_and_removes_only_loadtest_accounts(monkeypatch, make_user):
    monkeypatch.setenv("LOADTEST_PASSWORD", "Load-test-pass-2026")
    real = make_user("real_person")
    with override_settings(DEBUG=True):
        call_command("seed_loadtest", users=3, posts=2, follows=2)
        call_command("seed_loadtest", users=3, posts=2, follows=2)  # re-run is safe
        assert User.objects.filter(username__startswith="loadtest_").count() == 3
        assert Post.objects.filter(author__username__startswith="loadtest_").count() == 6
        call_command("seed_loadtest", delete=True)
    assert list(User.objects.values_list("username", flat=True)) == [real.username]
