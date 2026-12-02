"""AURI_PROVIDER = disabled (default) | anthropic | fake (dev/tests only)."""

from django.conf import settings
from django.core.exceptions import ImproperlyConfigured

from .base import AIFailed, AIProvider, AIUnavailable, ProviderTurn, ToolCall, Usage  # noqa: F401


def get_provider() -> AIProvider:
    name = settings.AURI_PROVIDER
    if name == "disabled":
        raise AIUnavailable("AURI is not configured on this server.")
    if name == "anthropic":
        from .anthropic_provider import AnthropicProvider

        return AnthropicProvider()
    if name == "fake":
        if not settings.ALLOW_FAKE_PROVIDERS:
            raise ImproperlyConfigured("The fake AI provider is only allowed in development/tests.")
        from .fake import FakeAIProvider

        return FakeAIProvider()
    raise ImproperlyConfigured(f"Unknown AURI_PROVIDER: {name!r}")
