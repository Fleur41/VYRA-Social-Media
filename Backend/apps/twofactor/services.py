"""Turning two-factor authentication on and off, and checking codes."""

import hashlib
import hmac
import secrets

from django.conf import settings
from django.core import signing
from django.core.cache import cache
from django.db import transaction
from django.utils import timezone

from . import crypto, totp
from .models import RecoveryCode, TwoFactorDevice

RECOVERY_CODE_COUNT = 10
RECOVERY_ALPHABET = "abcdefghjkmnpqrstuvwxyz"  # letters only (never mistaken for a 6-digit code), no i/l/o
CHALLENGE_SALT = "vyra.twofactor.challenge"
LOCK_WINDOW_SECONDS = 15 * 60


class TooManyAttempts(Exception):
    pass


def is_privileged(user):
    """Staff, superusers and moderators: the accounts that must use two-factor authentication."""
    return bool(
        user
        and user.is_authenticated
        and (user.is_staff or user.is_superuser or user.has_perm("moderation.review_report"))
    )


def confirmed_device(user):
    return TwoFactorDevice.objects.filter(user=user, confirmed_at__isnull=False).first()


def is_enabled(user):
    return TwoFactorDevice.objects.filter(user=user, confirmed_at__isnull=False).exists()


def recovery_codes_left(user):
    return RecoveryCode.objects.filter(user=user, used_at__isnull=True).count()


def _issuer():
    return settings.TWO_FACTOR_ISSUER


def pending_setup(user, *, restart=False):
    """
    (secret, otpauth_uri) for an account that's setting up. Reuses the unconfirmed secret so a
    reload doesn't break a half-scanned QR code, unless `restart`. None if already on.
    """
    device = TwoFactorDevice.objects.filter(user=user).first()
    if device and device.confirmed_at:
        return None
    if device is None or restart:
        secret = totp.new_secret()
        TwoFactorDevice.objects.update_or_create(
            user=user, defaults={"secret_encrypted": crypto.encrypt(secret), "confirmed_at": None, "last_used_step": 0}
        )
    else:
        secret = crypto.decrypt(device.secret_encrypted)
    return secret, totp.provisioning_uri(secret, user.username, _issuer())


def _hash(code):
    normalized = "".join(ch for ch in code.lower() if ch.isalnum())
    return hmac.new(settings.SECRET_KEY.encode(), f"recovery:{normalized}".encode(), hashlib.sha256).hexdigest()


def _new_recovery_codes(user):
    RecoveryCode.objects.filter(user=user).delete()
    codes = []
    for _ in range(RECOVERY_CODE_COUNT):
        raw = "".join(secrets.choice(RECOVERY_ALPHABET) for _ in range(10))
        codes.append(f"{raw[:5]}-{raw[5:]}")
    RecoveryCode.objects.bulk_create([RecoveryCode(user=user, code_hash=_hash(c)) for c in codes])
    return codes


def _lock_key(user):
    return f"2fa:fail:{user.pk}"


def _check_lock(user):
    if (cache.get(_lock_key(user)) or 0) >= settings.TWO_FACTOR_MAX_ATTEMPTS:
        raise TooManyAttempts


def _count_failure(user, request):
    from apps.accounts.models import SecurityEvent
    from apps.accounts.services import record_event

    key = _lock_key(user)
    cache.add(key, 0, LOCK_WINDOW_SECONDS)
    try:
        cache.incr(key)
    except ValueError:  # expired between add and incr
        cache.set(key, 1, LOCK_WINDOW_SECONDS)
    record_event(user, SecurityEvent.Type.TWO_FACTOR_FAILED, request)


def confirm_setup(user, code, request=None):
    """The first correct code turns 2FA on. Returns the recovery codes (shown once), or None."""
    from apps.accounts.models import SecurityEvent
    from apps.accounts.services import record_event

    _check_lock(user)
    with transaction.atomic():
        device = TwoFactorDevice.objects.select_for_update().filter(user=user, confirmed_at__isnull=True).first()
        step = totp.match(crypto.decrypt(device.secret_encrypted), code) if device else None
        if step is None:
            ok = False
        else:
            device.confirmed_at = timezone.now()
            device.last_used_step = step
            device.save(update_fields=["confirmed_at", "last_used_step", "updated_at"])
            codes = _new_recovery_codes(user)
            ok = True
    if not ok:
        _count_failure(user, request)
        return None
    cache.delete(_lock_key(user))
    record_event(user, SecurityEvent.Type.TWO_FACTOR_ENABLED, request)
    return codes


def verify(user, code, request=None):
    """
    True if `code` is the current authenticator code or an unused recovery code (which is then
    used up). Raises TooManyAttempts after TWO_FACTOR_MAX_ATTEMPTS misses in 15 minutes.
    """
    from apps.accounts.models import SecurityEvent
    from apps.accounts.services import record_event

    _check_lock(user)
    code = (code or "").strip()
    used_recovery = False
    with transaction.atomic():
        device = TwoFactorDevice.objects.select_for_update().filter(user=user, confirmed_at__isnull=False).first()
        ok = False
        if device is not None:
            step = totp.match(crypto.decrypt(device.secret_encrypted), code, after_step=device.last_used_step)
            if step is not None:
                device.last_used_step = step
                device.save(update_fields=["last_used_step", "updated_at"])
                ok = True
            elif code and not code.isdigit():
                used_recovery = bool(
                    RecoveryCode.objects.filter(user=user, code_hash=_hash(code), used_at__isnull=True).update(
                        used_at=timezone.now()
                    )
                )
                ok = used_recovery
    if not ok:
        _count_failure(user, request)
        return False
    cache.delete(_lock_key(user))
    if used_recovery:
        record_event(user, SecurityEvent.Type.TWO_FACTOR_RECOVERY_USED, request)
    return True


def regenerate_recovery_codes(user):
    with transaction.atomic():
        return _new_recovery_codes(user)


def disable(user, request=None, *, by_staff=False):
    from apps.accounts.models import SecurityEvent
    from apps.accounts.services import record_event

    with transaction.atomic():
        TwoFactorDevice.objects.filter(user=user).delete()
        RecoveryCode.objects.filter(user=user).delete()
    record_event(user, SecurityEvent.Type.TWO_FACTOR_DISABLED, None if by_staff else request)


# ---------------------------------------------------------------------------
# Sign-in challenge: proves the password step passed, for the second step only.
# ---------------------------------------------------------------------------
def make_challenge(user):
    return signing.dumps({"u": str(user.pk), "sv": user.session_version}, salt=CHALLENGE_SALT, compress=True)


def read_challenge(token):
    from django.contrib.auth import get_user_model

    try:
        data = signing.loads(token, salt=CHALLENGE_SALT, max_age=settings.TWO_FACTOR_CHALLENGE_SECONDS)
    except signing.BadSignature:
        return None
    user = get_user_model().objects.filter(pk=data.get("u"), is_active=True).first()
    if user is None or user.session_version != data.get("sv"):
        return None
    return user


# ---------------------------------------------------------------------------
# Was the second factor passed for this request?
# ---------------------------------------------------------------------------
MFA_CLAIM = "mfa"
SESSION_KEY = "vyra_2fa"


def _session_value(user):
    return f"{user.pk}:{user.session_version}"


def mark_session(request):
    """Admin (browser) sessions: remember that this signed-in staff member passed 2FA."""
    request.session.cycle_key()
    request.session[SESSION_KEY] = _session_value(request.user)


def passed(request):
    """A token issued after the code was checked, or an admin session that passed it."""
    auth = getattr(request, "auth", None)
    if auth is not None and hasattr(auth, "get") and auth.get(MFA_CLAIM):
        return True
    session = getattr(request, "session", None)
    user = getattr(request, "user", None)
    return bool(
        session is not None and user and user.is_authenticated and session.get(SESSION_KEY) == _session_value(user)
    )


def staff_ok(request):
    """Privileged access is allowed: 2FA not required, or passed."""
    return not settings.STAFF_REQUIRE_2FA or passed(request)
