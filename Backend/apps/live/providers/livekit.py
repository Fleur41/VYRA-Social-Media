"""
LiveKit (self-hosted or LiveKit Cloud). Access tokens are JWTs signed with the
API secret, so issuing one needs no network call. Room admin calls use LiveKit's
Twirp HTTP API and are best effort: a failure is logged, never shown as success.
"""

import base64
import hashlib
import hmac
import json
import logging
import time
import uuid

import httpx
import jwt
from django.conf import settings
from django.core.exceptions import ImproperlyConfigured

from .base import JoinCredentials, LiveProvider

logger = logging.getLogger(__name__)


class InvalidWebhook(Exception):
    """The request wasn't signed by our LiveKit server, or its body was changed."""


def read_webhook(token, body):
    """LiveKit signs webhooks with a JWT (API secret) that carries the body's SHA-256."""
    try:
        claims = jwt.decode(
            token.removeprefix("Bearer "),
            settings.LIVEKIT_API_SECRET,
            algorithms=["HS256"],
            issuer=settings.LIVEKIT_API_KEY,
            options={"require": ["exp", "iss"]},
            leeway=10,
        )
        digest = base64.b64encode(hashlib.sha256(body).digest()).decode()
        if not hmac.compare_digest(str(claims.get("sha256", "")).encode(), digest.encode()):
            raise InvalidWebhook("body")
        event = json.loads(body)
    except (jwt.PyJWTError, ValueError) as exc:
        raise InvalidWebhook(type(exc).__name__) from exc
    if not isinstance(event, dict):
        raise InvalidWebhook("body")
    return event


class LiveKitProvider(LiveProvider):
    name = "livekit"

    def __init__(self):
        self.url = settings.LIVEKIT_URL
        self.key = settings.LIVEKIT_API_KEY
        self.secret = settings.LIVEKIT_API_SECRET
        if not (self.url and self.key and self.secret):
            raise ImproperlyConfigured(
                "LIVE_PROVIDER=livekit needs LIVEKIT_URL, LIVEKIT_API_KEY and LIVEKIT_API_SECRET."
            )
        self.ttl = settings.LIVE_TOKEN_TTL_SECONDS

    def _token(self, identity, video, name="", ttl=None):
        now = int(time.time())
        claims = {
            "iss": self.key,
            "sub": str(identity),
            "nbf": now,
            "exp": now + (ttl or self.ttl),
            "jti": uuid.uuid4().hex,
            "video": video,
        }
        if name:
            claims["name"] = name
        return jwt.encode(claims, self.secret, algorithm="HS256")

    def join_credentials(self, room, identity, display_name, *, can_publish):
        video = {
            "room": room,
            "roomJoin": True,
            "canSubscribe": True,
            "canPublish": can_publish,
            "canPublishData": False,  # chat goes through the VYRA API so it can be moderated
        }
        return JoinCredentials(url=self.url, token=self._token(identity, video, display_name), expires_in=self.ttl)

    def _api_url(self):
        url = settings.LIVEKIT_API_URL or self.url
        return url.replace("wss://", "https://", 1).replace("ws://", "http://", 1).rstrip("/")

    def _room_service(self, method, grant, body):
        """True when it worked or there was nothing left to do (404: the room or person is gone)."""
        token = self._token("vyra-server", grant, ttl=60)
        try:
            res = httpx.post(
                f"{self._api_url()}/twirp/livekit.RoomService/{method}",
                json=body,
                headers={"Authorization": f"Bearer {token}"},
                timeout=5.0,
            )
            if res.status_code < 400 or res.status_code == 404:
                return True
            logger.warning("livekit_call_failed method=%s status=%s", method, res.status_code)
        except httpx.HTTPError as exc:
            logger.warning("livekit_call_failed method=%s error=%s", method, type(exc).__name__)
        return False

    def end_room(self, room):
        # LiveKit wants roomCreate, not roomAdmin, to delete a room.
        return self._room_service("DeleteRoom", {"roomCreate": True}, {"room": room})

    def remove_participant(self, room, identity):
        grant = {"room": room, "roomAdmin": True}
        return self._room_service("RemoveParticipant", grant, {"room": room, "identity": str(identity)})
