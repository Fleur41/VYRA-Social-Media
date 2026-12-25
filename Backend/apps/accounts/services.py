"""Business logic for accounts: auth sessions, security events, account lifecycle."""

import logging

from django.contrib.auth import get_user_model
from django.db import transaction
from django.db.models import F
from rest_framework_simplejwt.token_blacklist.models import BlacklistedToken, OutstandingToken
from rest_framework_simplejwt.tokens import RefreshToken

from .authentication import SESSION_VERSION_CLAIM
from .models import SecurityEvent, UserSettings

logger = logging.getLogger(__name__)
User = get_user_model()


def client_ip(request):
    from common.net import client_ip as trusted_client_ip

    return trusted_client_ip(request)


def record_event(user, event_type, request=None):
    from .sessions import device_of

    device_name, platform = device_of(request)
    SecurityEvent.objects.create(
        user=user,
        event_type=event_type,
        device_name=device_name,
        platform=platform,
        ip_address=client_ip(request),
        user_agent=(request.META.get("HTTP_USER_AGENT", "")[:255] if request else ""),
    )
    logger.info("security_event type=%s user=%s", event_type, user.pk)


def issue_tokens(user, request=None, session=None, mfa=False):
    """
    A token pair for a new sign-in session (or `session`, to keep the same device). `mfa` marks
    tokens issued after a two-factor code was checked; staff endpoints require it.
    """
    from apps.twofactor.services import MFA_CLAIM

    from . import sessions

    session = session or sessions.start(user, request)
    refresh = RefreshToken.for_user(user)
    # All are copied into the access token too (and kept across refreshes).
    refresh[SESSION_VERSION_CLAIM] = user.session_version
    refresh[sessions.SESSION_CLAIM] = str(session.pk)
    if mfa:
        refresh[MFA_CLAIM] = True
    return {"access": str(refresh.access_token), "refresh": str(refresh)}


@transaction.atomic
def register_user(*, username, email, password, display_name="", birth_date=None, request=None, email_verified=False):
    """`password=None` makes an account without a password (Google or Apple sign-in)."""
    from .age import is_teen

    user = User(birth_date=birth_date)
    teen = is_teen(user)
    user = User.objects.create_user(
        username=username,
        email=email,
        password=password,
        display_name=display_name,
        birth_date=birth_date,
        is_private=teen,  # teens start private; they can change it later
        email_verified=email_verified,
    )
    UserSettings.objects.create(user=user)
    record_event(user, SecurityEvent.Type.REGISTER, request)
    if not email_verified:
        from . import verification

        verification.send(user)
    return user


def revoke_all_sessions(user):
    """Blacklist every refresh token and invalidate already-issued access tokens."""
    from . import sessions

    sessions.revoke_all(user)
    for token in OutstandingToken.objects.filter(user=user):
        BlacklistedToken.objects.get_or_create(token=token)
    # Signed-out phones must stop receiving pushes.
    from apps.notifications.models import Device

    Device.objects.filter(user=user).delete()
    # Live access tokens carry the old version and are now rejected.
    User.objects.filter(pk=user.pk).update(session_version=F("session_version") + 1)
    user.refresh_from_db(fields=["session_version"])


@transaction.atomic
def change_password(user, new_password, request=None):
    from . import email_change

    email_change.cancel(user)  # it may be a thief's
    user.set_password(new_password)
    user.save(update_fields=["password"])
    revoke_all_sessions(user)
    record_event(user, SecurityEvent.Type.PASSWORD_CHANGED, request)


@transaction.atomic
def set_privacy(user, is_private, request=None):
    """Switching to public auto-approves pending follow requests."""
    if user.is_private == is_private:
        return
    user.is_private = is_private
    user.save(update_fields=["is_private"])
    if not is_private:
        from apps.social_graph.services import approve_all_pending_requests

        approve_all_pending_requests(user)
    record_event(user, SecurityEvent.Type.PRIVACY_CHANGED, request)


@transaction.atomic
def delete_account(user):
    """
    Permanently delete the account. Related content (posts, comments, likes,
    follows, notifications, memberships...) cascades; media files are removed by
    post_delete signals; counters on other people's content are recounted.
    Retention rules are documented in docs/PRIVACY.md.
    """
    from .signals import account_deleting

    revoke_all_sessions(user)
    if user.avatar:
        user.avatar.delete(save=False)
    # Other apps note what will cascade away, then repair counters and hand over
    # shared things (community ownership) once the user is gone.
    cleanups = [fn for _, fn in account_deleting.send(sender=type(user), user=user) if callable(fn)]
    logger.info("account_deleted user=%s", user.pk)
    user.delete()
    from apps.analytics.counters import count

    transaction.on_commit(lambda: count("account_deletions"))
    for cleanup in cleanups:
        cleanup()


def reset_password(user, new_password, request):
    """A reset from an email link: the new password, every device signed out, and a security event."""
    from . import email_change

    email_change.cancel(user)
    user.set_password(new_password)
    user.save(update_fields=["password"])
    revoke_all_sessions(user)
    record_event(user, SecurityEvent.Type.PASSWORD_RESET, request)
