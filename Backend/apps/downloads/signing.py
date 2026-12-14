"""
Short-lived download links.

- S3 storage: the storage backend already returns pre-signed, expiring URLs.
- Local storage (dev): we issue a Django-signed token that a streaming view
  verifies, so links still expire and can't be guessed or reused forever.
"""

from django.conf import settings
from django.core import signing
from django.urls import reverse

from common.storage import file_url

SALT = "vyra.downloads"


def link_ttl():
    return settings.DOWNLOAD_LINK_TTL_SECONDS


def make_token(*, user_id, kind, object_id):
    return signing.dumps({"u": str(user_id), "k": kind, "o": str(object_id)}, salt=SALT, compress=True)


def read_token(token):
    return signing.loads(token, salt=SALT, max_age=link_ttl())


def signed_url(request, field_file, *, user_id, kind, object_id, filename):
    if settings.USE_S3:
        return file_url(field_file, filename, expire=link_ttl())
    token = make_token(user_id=user_id, kind=kind, object_id=object_id)
    return request.build_absolute_uri(reverse("download-file", kwargs={"token": token}))
