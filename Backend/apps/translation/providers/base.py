from dataclasses import dataclass


class ProviderError(Exception):
    """The provider failed (bad response, timeout). Safe to retry later."""


class ProviderUnavailable(ProviderError):
    """Translation isn't configured or the provider is down."""


@dataclass(frozen=True)
class TranslationResult:
    text: str
    source_language: str  # detected or given
    confidence: float | None = None  # detection confidence 0..1 when the provider reports it


class TranslationProvider:
    name = "base"
    model_version = ""

    def translate(self, text: str, target: str, source: str | None = None) -> TranslationResult:
        raise NotImplementedError


class DisabledProvider(TranslationProvider):
    name = "disabled"

    def translate(self, text, target, source=None):
        raise ProviderUnavailable("Translation is not configured on this server.")
