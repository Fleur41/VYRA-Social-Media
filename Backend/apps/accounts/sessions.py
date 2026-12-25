"""Server-side sign-in sessions ("Where you're signed in"). See LoginSession."""

from datetime import timedelta

from django.conf import settings
from django.core.cache import cache
from django.utils import timezone

from .models import LoginSession

SESSION_CLAIM = "sid"
PLATFORMS = {p.value for p in LoginSession.Platform}


def _revoked_key(sid):
    return f"sess:revoked:{sid}"


def device_of(request):
    """(name, platform) as the device gives them; the platform is empty when it isn't one we know."""
    meta = request.META if request is not None else {}
    platform = (meta.get("HTTP_X_PLATFORM") or "").strip().lower()
    return (meta.get("HTTP_X_DEVICE_NAME") or "").strip()[:60], platform if platform in PLATFORMS else ""


def start(user, request=None):
    meta = request.META if request is not None else {}
    device_name, platform = device_of(request)
    from .services import client_ip

    session = LoginSession.objects.create(
        user=user,
        device_name=device_name,
        platform=platform or LoginSession.Platform.OTHER,
        app_version=(meta.get("HTTP_X_APP_VERSION") or "").strip()[:40],
        user_agent=(meta.get("HTTP_USER_AGENT") or "")[:255],
        ip_address=client_ip(request) if request is not None else None,
        last_seen_at=timezone.now(),
    )
    _count_active(session)
    return session


def _count_active(session):
    from apps.analytics.counters import mark_active

    mark_active(session.user_id, session.platform)


def touch(sid, request=None):
    """On every token refresh: still valid? Then record when and from where it was last used."""
    session = LoginSession.objects.filter(pk=sid, revoked_at__isnull=True).first()
    if session is None:
        return None
    from .services import client_ip

    session.last_seen_at = timezone.now()
    fields = ["last_seen_at", "updated_at"]
    if request is not None:
        session.ip_address = client_ip(request)
        fields.append("ip_address")
    session.save(update_fields=fields)
    _count_active(session)
    return session


def is_revoked(sid):
    return bool(cache.get(_revoked_key(sid)))


def revoke(session):
    """Sign one device out: refresh stops now; access tokens are refused via a short-lived cache flag."""
    from apps.notifications.models import Device

    if session.revoked_at is None:
        session.revoked_at = timezone.now()
        session.save(update_fields=["revoked_at", "updated_at"])
    lifetime = settings.SIMPLE_JWT["ACCESS_TOKEN_LIFETIME"].total_seconds()
    cache.set(_revoked_key(session.pk), True, int(lifetime) + 60)
    Device.objects.filter(session=session).delete()  # that phone stops getting pushes


def revoke_all(user):
    LoginSession.objects.filter(user=user, revoked_at__isnull=True).update(revoked_at=timezone.now())


def active_for(user):
    cutoff = timezone.now() - settings.SIMPLE_JWT["REFRESH_TOKEN_LIFETIME"]
    return LoginSession.objects.filter(user=user, revoked_at__isnull=True, last_seen_at__gte=cutoff).order_by(
        "-last_seen_at"
    )


def purge_old():
    """Forget sessions signed out or unused for SESSION_RETENTION_DAYS."""
    cutoff = timezone.now() - timedelta(days=settings.SESSION_RETENTION_DAYS)
    stale = LoginSession.objects.filter(last_seen_at__lt=cutoff) | LoginSession.objects.filter(revoked_at__lt=cutoff)
    deleted, _ = stale.delete()
    return deleted
