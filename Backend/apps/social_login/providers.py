"""
Verifies Google and Apple ID tokens on the server. The app gets an ID token from the platform
SDK (Credential Manager for Google, Sign in with Apple) and sends it here; we check the
signature against the provider's published keys, the issuer, the audience (our client ids),
expiry and, when given, the nonce. Nothing from the token is trusted before that.

A provider is off until its client ids are configured (GOOGLE_OAUTH_CLIENT_IDS,
APPLE_CLIENT_IDS); until then the endpoint answers an honest 503.
"""

import hashlib
import hmac
from dataclasses import dataclass

import jwt
from django.conf import settings


class ProviderUnavailable(Exception):
    pass


class InvalidToken(Exception):
    pass


@dataclass(frozen=True)
class ProviderConfig:
    jwks_url: str
    issuers: tuple
    setting: str
    hashed_nonce: bool  # Apple puts sha256(nonce) in the token; Google puts the nonce itself


PROVIDERS = {
    "google": ProviderConfig(
        jwks_url="https://www.googleapis.com/oauth2/v3/certs",
        issuers=("https://accounts.google.com", "accounts.google.com"),
        setting="GOOGLE_OAUTH_CLIENT_IDS",
        hashed_nonce=False,
    ),
    "apple": ProviderConfig(
        jwks_url="https://appleid.apple.com/auth/keys",
        issuers=("https://appleid.apple.com",),
        setting="APPLE_CLIENT_IDS",
        hashed_nonce=True,
    ),
}


@dataclass(frozen=True)
class VerifiedIdentity:
    provider: str
    subject: str
    email: str
    email_verified: bool
    name: str


_jwk_clients = {}


def _jwk_client(url):
    # PyJWKClient caches the key set and refetches when a token names an unknown key id.
    if url not in _jwk_clients:
        _jwk_clients[url] = jwt.PyJWKClient(url, cache_keys=True, lifespan=3600, timeout=5)
    return _jwk_clients[url]


def signing_key(provider, token):
    """The provider's public key for this token (replaced in tests)."""
    try:
        return _jwk_client(PROVIDERS[provider].jwks_url).get_signing_key_from_jwt(token).key
    except jwt.PyJWKClientConnectionError as exc:
        raise ProviderUnavailable("Couldn't reach the sign-in provider. Try again.") from exc
    except jwt.PyJWKClientError as exc:
        raise InvalidToken("Unknown signing key.") from exc


def client_ids(provider):
    return [c for c in getattr(settings, PROVIDERS[provider].setting, []) if c]


def is_configured(provider):
    return provider in PROVIDERS and bool(client_ids(provider))


def verify(provider, id_token, nonce=None):
    if provider not in PROVIDERS:
        raise InvalidToken("Unknown provider.")
    if not is_configured(provider):
        raise ProviderUnavailable(f"Sign in with {provider.title()} isn't available.")
    config = PROVIDERS[provider]
    try:
        claims = jwt.decode(
            id_token,
            signing_key(provider, id_token),
            algorithms=["RS256", "ES256"],
            audience=client_ids(provider),
            issuer=list(config.issuers),
            options={"require": ["iss", "sub", "aud", "exp", "iat"]},
            leeway=30,
        )
    except jwt.PyJWTError as exc:
        raise InvalidToken("This sign-in token isn't valid. Try again.") from exc

    if nonce is not None or "nonce" in claims:
        expected = hashlib.sha256(nonce.encode()).hexdigest() if (nonce and config.hashed_nonce) else nonce
        if not expected or not hmac.compare_digest(str(claims.get("nonce", "")), expected):
            raise InvalidToken("This sign-in token doesn't match the request.")

    verified = claims.get("email_verified", False)
    if isinstance(verified, str):  # Apple sends "true"/"false"
        verified = verified.lower() == "true"
    return VerifiedIdentity(
        provider=provider,
        subject=str(claims["sub"]),
        email=(claims.get("email") or "").strip().lower(),
        email_verified=bool(verified),
        name=(claims.get("name") or "")[:50],
    )
