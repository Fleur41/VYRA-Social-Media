"""
WebSocket authentication with the same JWT access tokens as the REST API.

Clients connect to  wss://host/ws/?token=<access token>  (WebSocket clients on
Android can't always set headers). Tokens are short-lived (15 min) and checked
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


class JWTAuthMiddleware:
    def __init__(self, inner):
        self.inner = inner

    async def __call__(self, scope, receive, send):
        params = parse_qs(scope.get("query_string", b"").decode())
        token = (params.get("token") or [""])[0]
        scope = dict(scope)
        if token:
            scope["user"], scope["token_exp"] = await user_from_token(token)
        else:
            scope["user"], scope["token_exp"] = AnonymousUser(), None
        return await self.inner(scope, receive, send)
