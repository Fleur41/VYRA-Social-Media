from .base import TranslationProvider, TranslationResult


class FakeProvider(TranslationProvider):
    """Deterministic, offline test double. Never enabled in production."""

    name = "fake"
    model_version = "fake-1"

    def translate(self, text, target, source=None):
        return TranslationResult(text=f"[{target}] {text}", source_language=source or "en", confidence=0.99)
