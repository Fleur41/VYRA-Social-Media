"""
Live video never flows through Django. A media server (an SFU such as LiveKit)
carries audio and video; Django decides who may publish or watch and hands out
short-lived join credentials. See docs/ARCHITECTURE.md (ADR-023).
"""

from dataclasses import dataclass

from rest_framework import status
from rest_framework.exceptions import APIException


class LiveUnavailable(APIException):
    """Live isn't configured on this server. Shown as an honest 503, never a fake stream."""

    status_code = status.HTTP_503_SERVICE_UNAVAILABLE
    default_detail = "Live video isn't available on this server yet."
    default_code = "live_unavailable"


@dataclass
class JoinCredentials:
    url: str  # media server URL the app connects to
    token: str
    expires_in: int  # seconds; the token is only needed to connect


class LiveProvider:
    name = "base"

    def join_credentials(self, room, identity, display_name, *, can_publish) -> JoinCredentials:
        raise NotImplementedError

    def end_room(self, room) -> bool:
        """Disconnect everyone. Returns whether it worked; a failure is logged, not raised."""
        raise NotImplementedError

    def remove_participant(self, room, identity) -> bool:
        """Kick one participant. Returns whether it worked; they can't get a new token either way."""
        raise NotImplementedError
