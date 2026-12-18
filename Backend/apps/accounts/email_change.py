"""
Changing the email address (ADR-049). The new address takes over only once the link sent to it is
opened, so a typo or a stranger's address changes nothing. The old address is told when a change is
asked for, while it can still stop it, and again once it has happened.
"""

from datetime import timedelta

from django.conf import settings
from django.core import signing
from django.core.mail import send_mail
from django.db import IntegrityError, transaction
from django.utils import timezone

SALT = "vyra.email-change"


def _mail(subject, message, to):
    transaction.on_commit(lambda: send_mail(subject=subject, message=message, from_email=None, recipient_list=[to]))


def _oldest_valid():
    return timezone.now() - timedelta(days=settings.EMAIL_VERIFY_DAYS)


def expires_at(change):
    return change.requested_at + timedelta(days=settings.EMAIL_VERIFY_DAYS)


def pending(user):
    """The change waiting for its link to be opened, or None."""
    from .models import EmailChange

    return EmailChange.objects.filter(user=user, requested_at__gt=_oldest_valid()).first()


def _send_link(user, change):
    token = signing.dumps({"c": str(change.pk)}, salt=SALT)
    _mail(
        "Confirm your new email for VYRA",
        f"Hi {user.username},\n\nConfirm this address to use it for your VYRA account "
        f"(link valid for {settings.EMAIL_VERIFY_DAYS} days):\n{settings.EMAIL_VERIFY_URL}?token={token}\n\n"
        "Until then your account keeps its current email. If you didn't ask for this, you can ignore this email.",
        change.email,
    )


@transaction.atomic
def request_change(user, email, request=None):
    """Replaces any earlier request, whose link stops working."""
    from .models import EmailChange, SecurityEvent
    from .services import record_event

    EmailChange.objects.filter(user=user).delete()
    change = EmailChange.objects.create(user=user, email=email)
    _send_link(user, change)
    if user.email:
        _mail(
            "Your VYRA email is about to change",
            f"Hi {user.username},\n\nSomeone signed in to your account asked to move it to another email address. "
            "Nothing changes until that address is confirmed.\n\n"
            "If this wasn't you, change your password in VYRA now: that cancels it and signs out every other device.",
            user.email,
        )
    record_event(user, SecurityEvent.Type.EMAIL_CHANGE_REQUESTED, request)
    return change


def resend(user):
    """The same link again, with its full time to be opened. None when nothing is waiting."""
    change = pending(user)
    if change is None:
        return None
    change.requested_at = timezone.now()
    change.save(update_fields=["requested_at"])
    _send_link(user, change)
    return change


def cancel(user):
    from .models import EmailChange

    EmailChange.objects.filter(user=user).delete()


@transaction.atomic
def confirm(token, request=None):
    """The user with their new address, or None for a bad, expired, cancelled or replaced link."""
    from .models import EmailChange, SecurityEvent, User
    from .services import record_event

    try:
        data = signing.loads(token, salt=SALT)
    except signing.BadSignature:
        return None
    change = (
        EmailChange.objects.select_for_update()
        .filter(pk=data.get("c"), requested_at__gt=_oldest_valid(), user__is_active=True)
        .first()
    )
    if change is None:
        return None
    user = User.objects.select_for_update().get(pk=change.user_id)
    old = user.email
    user.email = change.email
    user.email_verified = True
    try:
        with transaction.atomic():
            user.save(update_fields=["email", "email_verified"])
    except IntegrityError:  # someone made an account with it in the meantime
        return None
    change.delete()
    record_event(user, SecurityEvent.Type.EMAIL_CHANGED, request)
    if old:
        _mail(
            "Your VYRA email was changed",
            f"Hi {user.username},\n\nYour VYRA account now uses another email address, and this one no longer works "
            f"for signing in or resetting your password.\n\nIf this wasn't you, write to {settings.SUPPORT_EMAIL}.",
            old,
        )
    return user


def purge_expired():
    from .models import EmailChange

    deleted, _ = EmailChange.objects.filter(requested_at__lte=_oldest_valid()).delete()
    return deleted
