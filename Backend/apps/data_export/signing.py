"""Short-lived export links: pre-signed by S3 in production; a Django-signed token on local storage."""

from django.conf import settings
from django.core import signing
from django.urls import reverse

from common.storage import file_url

SALT = "vyra.data-export"


def link_ttl():
    return settings.DOWNLOAD_LINK_TTL_SECONDS


def make_token(export):
    return signing.dumps({"e": str(export.pk), "u": str(export.user_id)}, salt=SALT)


def read_token(token):
    return signing.loads(token, salt=SALT, max_age=link_ttl())


def download_url(request, export):
    if settings.USE_S3:
        return file_url(export.file, "vyra-data.zip", expire=link_ttl())
    return request.build_absolute_uri(reverse("data-export-file", kwargs={"token": make_token(export)}))
