import html

import httpx

from .base import ProviderError, ProviderUnavailable, TranslationProvider, TranslationResult

ENDPOINT = "https://translation.googleapis.com/language/translate/v2"
TIMEOUT = httpx.Timeout(10.0, connect=3.0)


class GoogleTranslateProvider(TranslationProvider):
    """Google Cloud Translation API v2 (Basic) with an API key."""

    name = "google"
    model_version = "google-v2-nmt"

    def __init__(self, api_key, transport=None):
        if not api_key:
            raise ProviderUnavailable("GOOGLE_TRANSLATE_API_KEY is not set.")
        self.api_key = api_key
        self.transport = transport

    def translate(self, text, target, source=None):
        params = {"key": self.api_key}
        body = {"q": text, "target": {"zh-hans": "zh-CN"}.get(target, target), "format": "text"}
        if source:
            body["source"] = source
        try:
            with httpx.Client(timeout=TIMEOUT, transport=self.transport) as client:
                res = client.post(ENDPOINT, params=params, json=body)
        except httpx.HTTPError as exc:
            raise ProviderUnavailable("Translation service is unreachable.") from exc
        if res.status_code >= 500 or res.status_code == 429:
            raise ProviderUnavailable("Translation service is busy.")
        if res.status_code != 200:
            raise ProviderError(f"Translation rejected ({res.status_code}).")
        item = res.json()["data"]["translations"][0]
        return TranslationResult(
            text=html.unescape(item["translatedText"]),
            source_language=source or item.get("detectedSourceLanguage", "und"),
        )
