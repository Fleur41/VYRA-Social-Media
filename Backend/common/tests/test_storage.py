from urllib.parse import parse_qs, urlparse

from common.storage import MediaStorage

KEYS = {"access_key": "test-key", "secret_key": "test-secret", "region_name": "us-east-1"}


def _storage(**options):
    return MediaStorage(bucket_name="media", endpoint_url="http://s3:8333", **KEYS, **options)


def test_links_are_signed_for_the_public_address():
    url = urlparse(_storage(public_endpoint_url="https://files.example.com").url("posts/a b.jpg"))
    assert (url.scheme, url.netloc) == ("https", "files.example.com")
    assert url.path in ("/media/posts/a%20b.jpg", "/media/posts/a b.jpg")
    query = parse_qs(url.query)
    assert "X-Amz-Signature" in query
    assert query["X-Amz-Expires"] == ["3600"]


def test_without_a_public_address_links_use_the_server_address():
    url = urlparse(_storage().url("posts/a.jpg", expire=60))
    assert url.netloc == "s3:8333"
    assert parse_qs(url.query)["X-Amz-Expires"] == ["60"]


def test_the_storage_can_be_copied_between_processes():
    import pickle

    storage = _storage(public_endpoint_url="http://localhost:8333")
    storage.url("x.jpg")
    copy = pickle.loads(pickle.dumps(storage))
    assert urlparse(copy.url("x.jpg")).netloc == "localhost:8333"


def test_links_use_signature_version_4():
    query = parse_qs(urlparse(_storage().url("a.jpg")).query)
    assert query["X-Amz-Algorithm"] == ["AWS4-HMAC-SHA256"]


def test_file_links_keep_the_files_own_name():
    from types import SimpleNamespace

    from common.storage import file_url

    field = SimpleNamespace(storage=_storage(public_endpoint_url="http://localhost:8333"), name="chat/9f1c.pdf")
    query = parse_qs(urlparse(file_url(field, "Notes für Amina.pdf", expire=300)).query)
    assert query["response-content-disposition"] == ["attachment; filename*=utf-8''Notes%20f%C3%BCr%20Amina.pdf"]
    assert query["X-Amz-Expires"] == ["300"]
    inline = parse_qs(urlparse(file_url(field, "a.pdf", as_attachment=False)).query)
    assert inline["response-content-disposition"] == ['inline; filename="a.pdf"']
