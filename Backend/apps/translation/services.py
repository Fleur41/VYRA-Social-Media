import hashlib
import logging

from django.db import IntegrityError, transaction
from rest_framework.exceptions import APIException, ValidationError

from .models import Translation
from .providers import ProviderError, ProviderUnavailable, get_provider

logger = logging.getLogger(__name__)
MAX_CHARS = 5000


class TranslationUnavailable(APIException):
    status_code = 503
    default_detail = "Translation is temporarily unavailable. The original text is shown."
    default_code = "translation_unavailable"


class TranslationFailed(APIException):
    status_code = 502
    default_detail = "We couldn't translate this right now."
    default_code = "translation_failed"


def text_hash(text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def translate_content(*, source_type, source_id, text, target_language, source_language=None):
    """Return a cached or fresh Translation. Never touches the original content."""
    text = (text or "").strip()
    if not text:
        raise ValidationError({"detail": "There's no text to translate."})
    if len(text) > MAX_CHARS:
        raise ValidationError({"detail": "This text is too long to translate."})
    if source_language and source_language == target_language:
        raise ValidationError({"target_language": ["Source and target language are the same."]})

    try:
        provider = get_provider()
    except ProviderUnavailable as exc:
        raise TranslationUnavailable() from exc
    digest = text_hash(text)
    lookup = dict(
        source_type=source_type,
        source_id=source_id,
        source_hash=digest,
        target_language=target_language,
        provider=provider.name,
    )
    cached = Translation.objects.filter(**lookup).first()
    if cached and (not source_language or cached.source_language == source_language):
        return cached

    try:
        result = provider.translate(text, target_language, source=source_language)
    except ProviderUnavailable as exc:
        logger.warning("translation_unavailable provider=%s", provider.name)
        raise TranslationUnavailable() from exc
    except ProviderError as exc:
        logger.warning("translation_failed provider=%s error=%s", provider.name, exc)
        raise TranslationFailed() from exc

    values = dict(
        source_language=result.source_language,
        translated_text=result.text,
        model_version=provider.model_version,
    )
    try:
        with transaction.atomic():
            obj, _ = Translation.objects.update_or_create(**lookup, defaults=values)
    except IntegrityError:  # concurrent request cached it first
        obj = Translation.objects.get(**lookup)
    return obj
