"""
ICE servers for WebRTC.

TURN uses the coturn "REST API" scheme (use-auth-secret): credentials are
derived from a shared secret and expire, so nothing long-lived ships in the app.
    username   = "<unix expiry>:<user id>"
    credential = base64(HMAC-SHA1(TURN_SECRET, username))
"""

import base64
import hashlib
import hmac
import time

from django.conf import settings


def ice_servers_for(user):
    servers = [{"urls": list(settings.STUN_URLS)}] if settings.STUN_URLS else []
    turn_configured = bool(settings.TURN_URLS and settings.TURN_SECRET)
    ttl = settings.TURN_CREDENTIAL_TTL_SECONDS
    expires_at = int(time.time()) + ttl
    if turn_configured:
        username = f"{expires_at}:{user.pk}"
        digest = hmac.new(settings.TURN_SECRET.encode(), username.encode(), hashlib.sha1).digest()
        servers.append(
            {"urls": list(settings.TURN_URLS), "username": username, "credential": base64.b64encode(digest).decode()}
        )
    return {
        "ice_servers": servers,
        # Without TURN, calls fail on some networks (symmetric NAT); the app should say so, not pretend.
        "turn_configured": turn_configured,
        "ttl_seconds": ttl if turn_configured else None,
    }
