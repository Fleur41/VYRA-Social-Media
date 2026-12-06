"""
Sign in with Google or Apple (ADR-043). The provider proves identity; VYRA issues its own
JWTs, so there is still one source of truth for accounts and sessions.

Rules:
- A linked identity signs in to its VYRA account (two-factor and suspensions apply as usual).
- A new identity whose email already has a VYRA account is NOT linked automatically: the
  person signs in with their password and links it from Settings. That way a provider account
  can never take over an existing VYRA account.
- A new identity with a new email creates an account (username, date of birth and terms are
  still required, like normal sign-up) with no password until the person sets one.
"""

import re

from django.contrib.auth import get_user_model
from django.db import IntegrityError, transaction
from django.utils import timezone

from apps.accounts.models import SecurityEvent, username_validator
from apps.accounts.services import record_event, register_user

from .models import SocialIdentity

User = get_user_model()


class AccountExists(Exception):
    pass


class AlreadyLinked(Exception):
    pass


class LastSignInMethod(Exception):
    pass


def find_user(identity):
    link = (
        SocialIdentity.objects.select_related("user")
        .filter(provider=identity.provider, subject=identity.subject)
        .first()
    )
    if link is None:
        return None
    SocialIdentity.objects.filter(pk=link.pk).update(last_used_at=timezone.now())
    return link.user


def check_new_account_allowed(identity):
    if identity.email and User.objects.filter(email__iexact=identity.email).exists():
        raise AccountExists


def suggest_username(identity):
    base = re.sub(r"[^a-z0-9._]", "", (identity.email.split("@")[0] if identity.email else "").lower())
    base = base.strip(".")[:24] or "vyra.user"
    if len(base) < 3:
        base = f"{base}.vyra"
    candidate, n = base, 1
    while User.objects.filter(username__iexact=candidate).exists():
        n += 1
        candidate = f"{base[:24]}{n}"
    try:
        username_validator(candidate)
    except Exception:
        return ""
    return candidate


@transaction.atomic
def create_account(identity, *, username, birth_date, display_name="", request=None):
    check_new_account_allowed(identity)
    user = register_user(
        username=username,
        email=identity.email,
        password=None,  # no password until they set one (password/change/)
        display_name=display_name or identity.name,
        birth_date=birth_date,
        request=request,
        email_verified=identity.email_verified,
    )
    SocialIdentity.objects.create(
        user=user,
        provider=identity.provider,
        subject=identity.subject,
        email=identity.email,
        last_used_at=timezone.now(),
    )
    record_event(user, SecurityEvent.Type.SOCIAL_LINKED, request)
    return user


def link(user, identity, request=None):
    existing = SocialIdentity.objects.filter(provider=identity.provider, subject=identity.subject).first()
    if existing is not None:
        if existing.user_id == user.pk:
            return existing
        raise AlreadyLinked
    try:
        with transaction.atomic():
            link = SocialIdentity.objects.create(
                user=user, provider=identity.provider, subject=identity.subject, email=identity.email
            )
    except IntegrityError:
        raise AlreadyLinked from None  # another identity from this provider is linked already
    record_event(user, SecurityEvent.Type.SOCIAL_LINKED, request)
    return link


def unlink(user, provider, request=None):
    link = SocialIdentity.objects.filter(user=user, provider=provider).first()
    if link is None:
        return False
    others = SocialIdentity.objects.filter(user=user).exclude(pk=link.pk).exists()
    if not user.has_usable_password() and not others:
        raise LastSignInMethod
    link.delete()
    record_event(user, SecurityEvent.Type.SOCIAL_UNLINKED, request)
    return True
