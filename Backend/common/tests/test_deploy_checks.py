import os
import secrets
import subprocess
import sys
from pathlib import Path

from django.test import override_settings

from common.checks import check_vyra_deploy

BACKEND = Path(__file__).resolve().parents[2]


def prod_env(**overrides):
    """A complete production environment, without the developer's .env file."""
    env = {
        "PATH": os.environ.get("PATH", ""),
        "HOME": os.environ.get("HOME", ""),
        "DJANGO_READ_DOT_ENV": "false",
        "DJANGO_SETTINGS_MODULE": "config.settings.prod",
        "DJANGO_SECRET_KEY": secrets.token_urlsafe(50),
        "JWT_SIGNING_KEY": secrets.token_urlsafe(50),
        "DJANGO_ALLOWED_HOSTS": "api.vyra.example",
        "DATABASE_URL": "postgres://vyra:unused@db.invalid:5432/vyra",
        "REDIS_URL": "redis://redis.invalid:6379/0",
        "EMAIL_BACKEND": "django.core.mail.backends.smtp.EmailBackend",
        "DEFAULT_FROM_EMAIL": "VYRA <no-reply@vyra.example>",
        "SUPPORT_EMAIL": "support@vyra.example",
        "USE_S3": "true",
        "AWS_STORAGE_BUCKET_NAME": "vyra-media",
        "TWO_FACTOR_ENCRYPTION_KEY": secrets.token_urlsafe(50),
        "PASSWORD_RESET_URL": "https://api.vyra.example/account/reset-password/",
        "EMAIL_VERIFY_URL": "https://api.vyra.example/account/verify-email/",
    }
    env.update(overrides)
    return env


def run_check(**overrides):
    return subprocess.run(
        [sys.executable, "manage.py", "check", "--deploy", "--fail-level", "WARNING"],
        cwd=BACKEND,
        env=prod_env(**overrides),
        capture_output=True,
        text=True,
        timeout=120,
    )


def test_production_settings_pass_the_deploy_checklist():
    result = run_check()
    assert result.returncode == 0, result.stdout + result.stderr


def test_deploy_check_fails_on_fake_providers_and_ignores_debug_env():
    result = run_check(DJANGO_DEBUG="true", AURI_PROVIDER="fake")
    output = result.stdout + result.stderr
    assert result.returncode != 0 and "vyra.E001" in output
    assert "security.W018" not in output  # prod.py pins DEBUG off whatever the environment says


def _run_python(code, **overrides):
    return subprocess.run(
        [sys.executable, "-c", code],
        cwd=BACKEND,
        env=prod_env(**overrides),
        capture_output=True,
        text=True,
        timeout=120,
    )


DOCS_PERMISSIONS = (
    "import django; django.setup()\n"
    "from drf_spectacular.views import SpectacularAPIView\n"
    "print(sorted(c.__name__ for c in SpectacularAPIView.permission_classes))"
)


def test_api_docs_are_staff_only_in_production():
    assert _run_python(DOCS_PERMISSIONS).stdout.strip() == "['IsStaffWithTwoFactor']"
    assert _run_python(DOCS_PERMISSIONS, PUBLIC_API_DOCS="true").stdout.strip() == "['AllowAny']"


def _ids(**overrides):
    with override_settings(**overrides):
        return {issue.id for issue in check_vyra_deploy(None)}


def test_vyra_checks():
    ok = {
        "ALLOW_FAKE_PROVIDERS": False,
        "LIVE_PROVIDER": "disabled",
        "AURI_PROVIDER": "disabled",
        "PUSH_PROVIDER": "disabled",
        "TRANSLATION_PROVIDER": "disabled",
        "METRICS_ENABLED": False,
        "DEFAULT_FROM_EMAIL": "VYRA <no-reply@vyra.example>",
        "SUPPORT_EMAIL": "support@vyra.example",
        "SECRET_KEY": "a" * 50,
        "SIMPLE_JWT": {"SIGNING_KEY": "b" * 50},
        "USE_S3": True,
        "CACHES": {"default": {"BACKEND": "django.core.cache.backends.redis.RedisCache"}},
        "CHANNEL_LAYERS": {"default": {"BACKEND": "channels_redis.core.RedisChannelLayer"}},
        "STAFF_REQUIRE_2FA": True,
        "TWO_FACTOR_ENCRYPTION_KEY": "c" * 50,
        "PASSWORD_RESET_URL": "https://api.vyra.example/account/reset-password/",
        "EMAIL_VERIFY_URL": "https://api.vyra.example/account/verify-email/",
    }
    assert _ids(**ok) == set()
    assert _ids(**{**ok, "PASSWORD_RESET_URL": "vyra://auth/reset-password"}) == {"vyra.W004"}
    assert _ids(**{**ok, "LIVE_PROVIDER": "fake"}) == {"vyra.E001"}
    assert _ids(**{**ok, "METRICS_ENABLED": True, "METRICS_TOKEN": "short"}) == {"vyra.E002"}
    assert _ids(**{**ok, "DEFAULT_FROM_EMAIL": "VYRA <no-reply@vyra.local>"}) == {"vyra.E003"}
    assert _ids(**{**ok, "SUPPORT_EMAIL": "support@vyra.local"}) == {"vyra.E003"}
    assert _ids(**{**ok, "SIMPLE_JWT": {"SIGNING_KEY": "a" * 50}}) == {"vyra.W001"}
    assert _ids(**{**ok, "USE_S3": False}) == {"vyra.W002"}
    assert _ids(**{**ok, "STAFF_REQUIRE_2FA": False}) == {"vyra.E006"}
    assert _ids(**{**ok, "TWO_FACTOR_ENCRYPTION_KEY": ""}) == {"vyra.W003"}
    locmem = {"default": {"BACKEND": "django.core.cache.backends.locmem.LocMemCache"}}
    assert _ids(**{**ok, "CACHES": locmem}) == {"vyra.E004"}
    inmem = {"default": {"BACKEND": "channels.layers.InMemoryChannelLayer"}}
    assert _ids(**{**ok, "CHANNEL_LAYERS": inmem}) == {"vyra.E005"}
