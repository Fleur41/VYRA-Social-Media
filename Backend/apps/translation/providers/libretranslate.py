import httpx

from .base import ProviderError, ProviderUnavailable, TranslationProvider, TranslationResult

TIMEOUT = httpx.Timeout(10.0, connect=3.0)


class LibreTranslateProvider(TranslationProvider):
    """https://github.com/LibreTranslate/LibreTranslate — POST /translate."""

    name = "libretranslate"
    model_version = "libretranslate-v1"

    def __init__(self, base_url, api_key="", transport=None):
        if not base_url:
            raise ProviderUnavailable("LIBRETRANSLATE_URL is not set.")
        self.base_url = base_url.rstrip("/")
        self.api_key = api_key
        self.transport = transport

    def translate(self, text, target, source=None):
        payload = {"q": text, "source": _code(source) if source else "auto", "target": _code(target), "format": "text"}
        if self.api_key:
            payload["api_key"] = self.api_key
        try:
            with httpx.Client(timeout=TIMEOUT, transport=self.transport) as client:
                res = client.post(f"{self.base_url}/translate", json=payload)
        except httpx.HTTPError as exc:
            raise ProviderUnavailable("Translation service is unreachable.") from exc
        if res.status_code >= 500:
            raise ProviderUnavailable("Translation service error.")
        if res.status_code != 200:
            raise ProviderError(f"Translation rejected ({res.status_code}).")
        data = res.json()
        detected = data.get("detectedLanguage") or {}
        confidence = detected.get("confidence")
        return TranslationResult(
            text=data["translatedText"],
            source_language=source or _vyra_code(detected.get("language", "und")),
            confidence=(confidence / 100.0) if isinstance(confidence, (int, float)) else None,
        )


def _code(lang):
    # LibreTranslate uses "zh" / "zt"; VYRA stores Django codes like "zh-hans".
    return {"zh-hans": "zh"}.get(lang, lang)


def _vyra_code(lang):
    # Servers report detected Chinese as "zh" or "zh-Hans", depending on the version.
    lang = lang.lower()
    return {"zh": "zh-hans"}.get(lang, lang)
