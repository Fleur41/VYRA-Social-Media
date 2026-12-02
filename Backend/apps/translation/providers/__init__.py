"""
Translation provider abstraction. Pick one with TRANSLATION_PROVIDER:

  disabled        (default) translation unavailable -> API returns 503
  libretranslate  self-hostable open-source engine (LIBRETRANSLATE_URL, LIBRETRANSLATE_API_KEY)
  google          Google Cloud Translation v2 (GOOGLE_TRANSLATE_API_KEY)
  fake            deterministic test double — refused outside DEBUG/tests
"""

from django.conf import settings
from django.core.exceptions import ImproperlyConfigured

from .base import ProviderError, ProviderUnavailable, TranslationProvider, TranslationResult  # noqa: F401


def get_provider() -> TranslationProvider:
    name = settings.TRANSLATION_PROVIDER
    if name == "disabled":
        from .base import DisabledProvider

        return DisabledProvider()
    if name == "libretranslate":
        from .libretranslate import LibreTranslateProvider

        return LibreTranslateProvider(settings.LIBRETRANSLATE_URL, settings.LIBRETRANSLATE_API_KEY)
    if name == "google":
        from .google import GoogleTranslateProvider

        return GoogleTranslateProvider(settings.GOOGLE_TRANSLATE_API_KEY)
    if name == "fake":
        if not settings.ALLOW_FAKE_PROVIDERS:
            raise ImproperlyConfigured("The fake translation provider is only allowed in development/tests.")
        from .fake import FakeProvider

        return FakeProvider()
    raise ImproperlyConfigured(f"Unknown TRANSLATION_PROVIDER: {name!r}")
