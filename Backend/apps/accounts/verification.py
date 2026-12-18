"""
Email verification with a signed, expiring token. The token binds the account and the
address, so it stops working if the address ever changes. Nothing in VYRA is blocked
until you verify; it proves you own the address that password resets go to.
"""

from django.conf import settings
from django.core import signing
from django.core.mail import send_mail
from django.db import transaction

SALT = "vyra.email-verify"


def make_token(user):
    return signing.dumps({"u": str(user.pk), "e": user.email.lower()}, salt=SALT)


def send(user):
    if user.email_verified or not user.email:
        return False
    link = f"{settings.EMAIL_VERIFY_URL}?token={make_token(user)}"
    days = settings.EMAIL_VERIFY_DAYS
    transaction.on_commit(
        lambda: send_mail(
            subject="Confirm your email for VYRA",
            message=f"Hi {user.username},\n\nConfirm this is your email address (link valid for {days} days):\n"
            f"{link}\n\nIf you didn't create a VYRA account, you can ignore this email.",
            from_email=None,
            recipient_list=[user.email],
        )
    )
    return True


@transaction.atomic
def confirm(token, request=None):
    """
    The verified user, or None for a bad, expired or outdated token. Links for a changed address
    come here too, so the app and the web page need only one kind of link.
    """
    from . import email_change
    from .models import SecurityEvent, User
    from .services import record_event

    try:
        data = signing.loads(token, salt=SALT, max_age=settings.EMAIL_VERIFY_DAYS * 86400)
    except signing.SignatureExpired:
        return None
    except signing.BadSignature:
        return email_change.confirm(token, request)
    user = User.objects.filter(pk=data.get("u"), is_active=True).first()
    if user is None or user.email.lower() != data.get("e"):
        return None
    if not user.email_verified:
        user.email_verified = True
        user.save(update_fields=["email_verified"])
        record_event(user, SecurityEvent.Type.EMAIL_VERIFIED, request)
    return user
