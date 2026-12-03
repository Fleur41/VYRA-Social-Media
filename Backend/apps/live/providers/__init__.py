"""LIVE_PROVIDER = disabled (default) | livekit | fake (dev/tests only)."""

from django.conf import settings
from django.core.exceptions import ImproperlyConfigured

from .base import JoinCredentials, LiveProvider, LiveUnavailable  # noqa: F401


def get_provider() -> LiveProvider:
    name = settings.LIVE_PROVIDER
    if name == "disabled":
        raise LiveUnavailable()
    if name == "livekit":
        from .livekit import LiveKitProvider

        return LiveKitProvider()
    if name == "fake":
        if not settings.ALLOW_FAKE_PROVIDERS:
            raise ImproperlyConfigured("The fake live provider is only allowed in development/tests.")
        from .fake import FakeLiveProvider

        return FakeLiveProvider()
    raise ImproperlyConfigured(f"Unknown LIVE_PROVIDER: {name!r}")
