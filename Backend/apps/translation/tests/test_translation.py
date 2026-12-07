import json

import httpx
import pytest
from django.core.exceptions import ImproperlyConfigured

from apps.translation.models import Translation, TranslationFeedback
from apps.translation.providers import ProviderError, ProviderUnavailable, get_provider
from apps.translation.providers.google import GoogleTranslateProvider
from apps.translation.providers.libretranslate import LibreTranslateProvider

pytestmark = pytest.mark.django_db


def translate(client, target_type, target_id, **extra):
    return client.post("/api/v1/translate/", {"target_type": target_type, "target_id": target_id, **extra})


def test_translate_caption_uses_user_target_language(make_user, client_for, create_post):
    author, reader = make_user("author"), make_user("reader")
    post = create_post(author, "Dream bigger!")
    client_for(reader).patch("/api/v1/me/settings/", {"translation_target_language": "sw"}, format="json")
    res = translate(client_for(reader), "post", post["id"])
    assert res.status_code == 200, res.content
    body = res.json()
    assert body["translated_text"] == "[sw] Dream bigger!"
    assert body["original_text"] == "Dream bigger!"
    assert body["target_language"] == "sw"
    assert body["is_machine_translation"] is True
    # the original is untouched
    assert client_for(reader).get(f"/api/v1/posts/{post['id']}/").json()["caption"] == "Dream bigger!"


def test_translations_are_cached_and_invalidated_on_edit(make_user, client_for, create_post):
    author = make_user("author")
    post = create_post(author, "Hello")
    client = client_for(author)
    first = translate(client, "post", post["id"], target_language="fr").json()
    again = translate(client, "post", post["id"], target_language="fr").json()
    assert first["id"] == again["id"]
    assert Translation.objects.count() == 1
    client.patch(f"/api/v1/posts/{post['id']}/", {"caption": "Hello again"}, format="json")
    edited = translate(client, "post", post["id"], target_language="fr").json()
    assert edited["id"] != first["id"]
    assert edited["translated_text"] == "[fr] Hello again"


def test_manual_source_language_override(make_user, client_for, create_post):
    user = make_user()
    post = create_post(user, "Habari yako")
    res = translate(client_for(user), "post", post["id"], target_language="en", source_language="sw").json()
    assert res["source_language"] == "sw"
    same = translate(client_for(user), "post", post["id"], target_language="sw", source_language="sw")
    assert same.status_code == 400


def test_translate_comment_and_respect_visibility(make_user, client_for, create_post):
    author, outsider = make_user("author", is_private=True), make_user("outsider")
    post = create_post(author, "secret")
    comment = client_for(author).post(f"/api/v1/posts/{post['id']}/comments/", {"body": "Asante!"}).json()
    assert translate(client_for(author), "comment", comment["id"], target_language="en").status_code == 200
    assert translate(client_for(outsider), "post", post["id"], target_language="en").status_code == 404
    assert translate(client_for(outsider), "comment", comment["id"], target_language="en").status_code == 404


def test_empty_caption_cannot_be_translated(make_user, client_for, image_file):
    user = make_user()
    client = client_for(user)
    media = client.post("/api/v1/media/", {"file": image_file()}, format="multipart").json()
    post = client.post("/api/v1/posts/", {"media_ids": [media["id"]]}, format="json").json()
    assert translate(client, "post", post["id"], target_language="fr").status_code == 400


def test_disabled_provider_returns_503(make_user, client_for, create_post, settings):
    settings.TRANSLATION_PROVIDER = "disabled"
    user = make_user()
    post = create_post(user, "Hello")
    res = translate(client_for(user), "post", post["id"], target_language="fr")
    assert res.status_code == 503
    assert res.json()["error"]["code"] == "translation_unavailable"


def test_fake_provider_refused_in_production(settings):
    settings.ALLOW_FAKE_PROVIDERS = False
    settings.TRANSLATION_PROVIDER = "fake"
    with pytest.raises(ImproperlyConfigured):
        get_provider()


def test_feedback(make_user, client_for, create_post):
    user = make_user()
    post = create_post(user, "Hello")
    tr = translate(client_for(user), "post", post["id"], target_language="fr").json()
    url = f"/api/v1/translations/{tr['id']}/feedback/"
    assert client_for(user).post(url, {"rating": "bad", "comment": "wrong tense"}).status_code == 204
    assert client_for(user).post(url, {"rating": "good"}).status_code == 204
    assert TranslationFeedback.objects.get().rating == "good"


def test_languages_endpoint_is_public_and_marks_rtl(anon):
    langs = {lang["code"]: lang for lang in anon.get("/api/v1/languages/").json()}
    assert {"en", "sw", "ar", "fr"} <= langs.keys()
    assert langs["ar"]["rtl"] is True
    assert langs["sw"]["rtl"] is False


# --- provider adapters (no network: httpx.MockTransport) ---------------------


def test_libretranslate_adapter():
    def handler(request):
        body = json.loads(request.content)
        assert body == {"q": "Hello", "source": "auto", "target": "zh", "format": "text", "api_key": "k"}
        return httpx.Response(
            200, json={"translatedText": "你好", "detectedLanguage": {"language": "en", "confidence": 92}}
        )

    provider = LibreTranslateProvider("http://lt.local/", "k", transport=httpx.MockTransport(handler))
    result = provider.translate("Hello", "zh-hans")
    assert (result.text, result.source_language, result.confidence) == ("你好", "en", 0.92)


@pytest.mark.parametrize("reported", ["zh", "zh-Hans"])
def test_libretranslate_detected_chinese_uses_vyra_code(reported):
    response = {"translatedText": "Hello", "detectedLanguage": {"language": reported, "confidence": 90}}
    transport = httpx.MockTransport(lambda r: httpx.Response(200, json=response))
    result = LibreTranslateProvider("http://lt.local", transport=transport).translate("你好", "en")
    assert result.source_language == "zh-hans"


def test_libretranslate_maps_manual_chinese_source():
    def handler(request):
        assert json.loads(request.content)["source"] == "zh"
        return httpx.Response(200, json={"translatedText": "Hello"})

    provider = LibreTranslateProvider("http://lt.local", transport=httpx.MockTransport(handler))
    assert provider.translate("你好", "en", source="zh-hans").source_language == "zh-hans"


@pytest.mark.parametrize("status,exc", [(503, ProviderUnavailable), (400, ProviderError)])
def test_libretranslate_errors(status, exc):
    provider = LibreTranslateProvider(
        "http://lt.local", transport=httpx.MockTransport(lambda r: httpx.Response(status))
    )
    with pytest.raises(exc):
        provider.translate("Hello", "fr")


def test_google_adapter_unescapes_html():
    def handler(request):
        assert request.url.params["key"] == "secret"
        return httpx.Response(
            200, json={"data": {"translations": [{"translatedText": "C&#39;est bien", "detectedSourceLanguage": "en"}]}}
        )

    result = GoogleTranslateProvider("secret", transport=httpx.MockTransport(handler)).translate("It's good", "fr")
    assert result.text == "C'est bien"
    assert result.source_language == "en"


def test_network_failure_is_unavailable():
    def boom(request):
        raise httpx.ConnectError("down")

    with pytest.raises(ProviderUnavailable):
        GoogleTranslateProvider("k", transport=httpx.MockTransport(boom)).translate("hi", "fr")


def test_missing_credentials_are_unavailable():
    with pytest.raises(ProviderUnavailable):
        GoogleTranslateProvider("")
    with pytest.raises(ProviderUnavailable):
        LibreTranslateProvider("")
