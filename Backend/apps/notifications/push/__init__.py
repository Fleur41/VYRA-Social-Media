"""
Push notification delivery.

PUSH_PROVIDER = disabled (default) | fcm | fake (tests/dev only)

Payloads never contain private content (message text, captions) — only a
generic title, the actor's username and ids for deep links. The app fetches
the actual content over the authenticated API when opened.
"""

from django.conf import settings
from django.core.exceptions import ImproperlyConfigured

from .base import PushMessage, PushProvider, SendResult  # noqa: F401


def get_provider() -> PushProvider:
    name = settings.PUSH_PROVIDER
    if name == "disabled":
        from .base import DisabledPushProvider

        return DisabledPushProvider()
    if name == "fcm":
        from .fcm import FCMProvider

        return FCMProvider.from_settings()
    if name == "fake":
        if not settings.ALLOW_FAKE_PROVIDERS:
            raise ImproperlyConfigured("The fake push provider is only allowed in development/tests.")
        from .base import FakePushProvider

        return FakePushProvider()
    raise ImproperlyConfigured(f"Unknown PUSH_PROVIDER: {name!r}")
