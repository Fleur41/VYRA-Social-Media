"""
WebSocket authentication with the same JWT access tokens as the REST API.

The app sends the usual `Authorization: Bearer <access token>` header, which stays
out of access logs. Browsers can't set headers on a WebSocket, so they connect to
wss://host/ws/?token=<access token>  instead. Tokens are short-lived (15 min) and checked
against session revocation; the server closes the socket when the token expires.
"""

from urllib.parse import parse_qs

from channels.db import database_sync_to_async
from django.contrib.auth.models import AnonymousUser
from rest_framework.exceptions import AuthenticationFailed
from rest_framework_simplejwt.exceptions import InvalidToken, TokenError

from apps.accounts.authentication import VyraJWTAuthentication


@database_sync_to_async
def user_from_token(raw_token):
    auth = VyraJWTAuthentication()
    try:
        validated = auth.get_validated_token(raw_token)
        return auth.get_user(validated), validated.get("exp")
    except (InvalidToken, TokenError, AuthenticationFailed):
        return AnonymousUser(), None


def _token(scope):
    for name, value in scope.get("headers", []):
        if name == b"authorization":
            kind, _, token = value.decode("latin-1").partition(" ")
            return token.strip() if kind.lower() == "bearer" else ""
    params = parse_qs(scope.get("query_string", b"").decode())
    return (params.get("token") or [""])[0]


class JWTAuthMiddleware:
    def __init__(self, inner):
        self.inner = inner

    async def __call__(self, scope, receive, send):
        token = _token(scope)
        scope = dict(scope)
        if token:
            scope["user"], scope["token_exp"] = await user_from_token(token)
        else:
            scope["user"], scope["token_exp"] = AnonymousUser(), None
        return await self.inner(scope, receive, send)
