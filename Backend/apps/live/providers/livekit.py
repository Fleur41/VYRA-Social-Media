"""
LiveKit (self-hosted or LiveKit Cloud). Access tokens are JWTs signed with the
API secret, so issuing one needs no network call. Room admin calls use LiveKit's
Twirp HTTP API and are best effort: a failure is logged, never shown as success.
"""

import logging
import time
import uuid

import httpx
import jwt
from django.conf import settings
from django.core.exceptions import ImproperlyConfigured

from .base import JoinCredentials, LiveProvider

logger = logging.getLogger(__name__)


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
        return self.url.replace("wss://", "https://", 1).replace("ws://", "http://", 1).rstrip("/")

    def _room_service(self, method, room, body):
        token = self._token("vyra-server", {"room": room, "roomAdmin": True}, ttl=60)
        try:
            res = httpx.post(
                f"{self._api_url()}/twirp/livekit.RoomService/{method}",
                json=body,
                headers={"Authorization": f"Bearer {token}"},
                timeout=5.0,
            )
            if res.status_code >= 400:
                logger.warning("livekit_call_failed method=%s status=%s", method, res.status_code)
        except httpx.HTTPError as exc:
            logger.warning("livekit_call_failed method=%s error=%s", method, type(exc).__name__)

    def end_room(self, room):
        self._room_service("DeleteRoom", room, {"room": room})

    def remove_participant(self, room, identity):
        self._room_service("RemoveParticipant", room, {"room": room, "identity": str(identity)})
