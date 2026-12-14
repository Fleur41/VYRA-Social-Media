"""Media storage on S3 or an S3-compatible server."""

import threading

from django.utils.http import content_disposition_header
from storages.backends.s3 import S3Storage
from storages.utils import clean_name


class MediaStorage(S3Storage):
    """
    S3 storage whose signed links can use a different address than the server uses.

    With `public_endpoint_url` (AWS_S3_PUBLIC_ENDPOINT_URL), the server talks to the storage at
    `endpoint_url`, for example over a private network, while phones and browsers get links signed for
    the public address. A signed link includes its host in the signature, so it can't just be rewritten.
    """

    def get_default_settings(self):
        defaults = super().get_default_settings()
        # Signature version 4 works in every AWS region and on S3-compatible servers; some newer regions
        # (such as af-south-1, Cape Town) refuse the older version botocore would otherwise use for links.
        defaults["signature_version"] = defaults["signature_version"] or "s3v4"
        return {**defaults, "public_endpoint_url": None}

    def __init__(self, **settings):
        super().__init__(**settings)
        self._public = threading.local()

    def __getstate__(self):
        state = super().__getstate__()
        state.pop("_public", None)
        return state

    def __setstate__(self, state):
        super().__setstate__(state)
        self._public = threading.local()

    def url(self, name, parameters=None, expire=None, http_method=None):
        if not self.public_endpoint_url or self.custom_domain or not self.querystring_auth:
            return super().url(name, parameters, expire, http_method)
        params = dict(parameters or {}, Bucket=self.bucket_name, Key=self._normalize_name(clean_name(name)))
        return self._public_client().generate_presigned_url(
            "get_object",
            Params=params,
            ExpiresIn=self.querystring_expire if expire is None else expire,
            HttpMethod=http_method,
        )

    def _public_client(self):
        client = getattr(self._public, "client", None)
        if client is None:
            client = self._public.client = self._create_session().client(
                "s3",
                region_name=self.region_name,
                use_ssl=self.use_ssl,
                endpoint_url=self.public_endpoint_url,
                config=self.client_config,
                verify=self.verify,
            )
        return client


def file_url(field_file, filename, *, as_attachment=True, expire=None):
    """
    A signed link that saves (or shows) the file under `filename` rather than its storage name, the
    way Django's FileResponse does on local storage. Only for S3 storage.
    """
    disposition = content_disposition_header(as_attachment, filename)
    return field_file.storage.url(
        field_file.name, parameters={"ResponseContentDisposition": disposition}, expire=expire
    )
