"""
VYRA-specific production checks, run by `manage.py check --deploy` (CI runs it
against config.settings.prod; see common/tests/test_deploy_checks.py).
"""

from django.conf import settings
from django.core.checks import Error, Tags, Warning, register

PROVIDER_SETTINGS = ("AURI_PROVIDER", "LIVE_PROVIDER", "PUSH_PROVIDER", "TRANSLATION_PROVIDER")


@register(Tags.security, deploy=True)
def check_vyra_deploy(app_configs, **kwargs):
    issues = []
    fake = [name for name in PROVIDER_SETTINGS if getattr(settings, name, "") == "fake"]
    if settings.ALLOW_FAKE_PROVIDERS or fake:
        issues.append(
            Error(
                "Fake providers are enabled.",
                hint=f"Use real providers or 'disabled' ({', '.join(fake) or 'ALLOW_FAKE_PROVIDERS'}).",
                id="vyra.E001",
            )
        )
    if settings.METRICS_ENABLED and len(settings.METRICS_TOKEN) < 32:
        issues.append(Error("METRICS_TOKEN must be at least 32 characters when metrics are on.", id="vyra.E002"))
    for name in ("DEFAULT_FROM_EMAIL", "SUPPORT_EMAIL"):
        if getattr(settings, name).rstrip(">").endswith(".local"):
            issues.append(Error(f"{name} uses a .local address.", id="vyra.E003"))
    if settings.SIMPLE_JWT["SIGNING_KEY"] == settings.SECRET_KEY:
        issues.append(
            Warning(
                "JWT_SIGNING_KEY is the Django SECRET_KEY.",
                hint="Set a separate JWT_SIGNING_KEY so either can be rotated on its own (docs/OPERATIONS.md).",
                id="vyra.W001",
            )
        )
    if not settings.USE_S3:
        issues.append(
            Warning(
                "Media is stored on the local filesystem.",
                hint="Set USE_S3=true: local media isn't shared between instances or covered by database backups.",
                id="vyra.W002",
            )
        )
    if not settings.STAFF_REQUIRE_2FA:
        issues.append(
            Error(
                "STAFF_REQUIRE_2FA is off.",
                hint="Staff and moderators must use two-factor authentication in production.",
                id="vyra.E006",
            )
        )
    if not settings.TWO_FACTOR_ENCRYPTION_KEY:
        issues.append(
            Warning(
                "TWO_FACTOR_ENCRYPTION_KEY isn't set.",
                hint="Authenticator secrets are then encrypted with SECRET_KEY, and rotating it resets everyone's 2FA.",
                id="vyra.W003",
            )
        )
    for name in ("PASSWORD_RESET_URL", "EMAIL_VERIFY_URL"):
        if not getattr(settings, name).startswith("https://"):
            issues.append(
                Warning(
                    f"{name} isn't a web address.",
                    hint="Many mail apps don't open vyra:// links. Use an App Link or this server's "
                    "/account/reset-password/ or /account/verify-email/ page (docs/DEPLOYMENT.md).",
                    id="vyra.W004",
                )
            )
    for alias, cache in settings.CACHES.items():
        if "locmem" in cache["BACKEND"] or "dummy" in cache["BACKEND"]:
            issues.append(Error(f"Cache '{alias}' is per-process; throttles and quotas need Redis.", id="vyra.E004"))
    if "InMemory" in settings.CHANNEL_LAYERS["default"]["BACKEND"]:
        issues.append(Error("The in-memory channel layer can't deliver across processes.", id="vyra.E005"))
    return issues
