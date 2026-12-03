"""
Age rules. Birth dates are collected at sign-up, used only for these checks and
never shown to anyone else. Accounts created before age collection have no birth
date ("unknown") and are treated as adults until they add one (see ADR-026).
"""

from datetime import date

from django.conf import settings


def age_on(birth_date, today=None):
    today = today or date.today()
    return today.year - birth_date.year - ((today.month, today.day) < (birth_date.month, birth_date.day))


def age_of(user):
    birth_date = getattr(user, "birth_date", None)
    return age_on(birth_date) if birth_date else None


def is_teen(user):
    age = age_of(user)
    return age is not None and age < settings.ADULT_AGE


def meets(user, min_age):
    age = age_of(user)
    return age is None or age >= min_age


def age_group(user):
    age = age_of(user)
    if age is None:
        return "unknown"
    return "teen" if age < settings.ADULT_AGE else "adult"


def validate_birth_date(value):
    """Raise ValueError with a user-facing message when the date isn't acceptable for sign-up."""
    age = age_on(value)
    if value > date.today() or age > 120:
        raise ValueError("Enter a real date of birth.")
    if age < settings.MIN_SIGNUP_AGE:
        raise ValueError(f"You must be at least {settings.MIN_SIGNUP_AGE} to use VYRA.")
