"""
Time-based one-time passwords (RFC 6238: HMAC-SHA1, 6 digits, 30-second steps), as used by
Google Authenticator, Microsoft Authenticator, 1Password and others. Standard library only.
"""

import base64
import hashlib
import hmac
import secrets
import struct
import time
from urllib.parse import quote, urlencode

DIGITS = 6
PERIOD = 30


def new_secret():
    """160 random bits, base32 without padding (what authenticator apps expect)."""
    return base64.b32encode(secrets.token_bytes(20)).decode().rstrip("=")


def _key(secret):
    return base64.b32decode(secret.upper() + "=" * (-len(secret) % 8))


def code_at(secret, step, digits=DIGITS):
    digest = hmac.new(_key(secret), struct.pack(">Q", step), hashlib.sha1).digest()
    offset = digest[-1] & 0x0F
    number = (struct.unpack(">I", digest[offset : offset + 4])[0] & 0x7FFFFFFF) % 10**digits
    return f"{number:0{digits}d}"


def current_step(now=None):
    return int((time.time() if now is None else now) // PERIOD)


def match(secret, code, *, after_step=0, window=1, now=None):
    """
    The time step `code` belongs to, allowing `window` steps of clock drift either way, or None.
    Steps at or before `after_step` are refused, so a code can't be used twice.
    """
    code = "".join(ch for ch in str(code) if ch.isdigit())
    if len(code) != DIGITS:
        return None
    step = current_step(now)
    found = None
    for candidate in range(step - window, step + window + 1):
        # Compare every candidate (constant work), keep the match.
        if hmac.compare_digest(code_at(secret, candidate), code) and candidate > after_step:
            found = candidate
    return found


def provisioning_uri(secret, account, issuer):
    """otpauth:// link; authenticator apps import it from a QR code or a tap."""
    label = f"{quote(issuer)}:{quote(account)}"
    params = urlencode({"secret": secret, "issuer": issuer, "algorithm": "SHA1", "digits": DIGITS, "period": PERIOD})
    return f"otpauth://totp/{label}?{params}"
