"""
Every API route needs a signed-in user unless it is listed here on purpose.
A new public endpoint must be added to PUBLIC deliberately, with a reason.
"""

import re
import uuid

import pytest
from django.urls import URLResolver, get_resolver

pytestmark = pytest.mark.django_db

PUBLIC = {
    "api/v1/health/live/": "load balancer probe",
    "api/v1/health/ready/": "load balancer probe",
    "api/v1/auth/register/": "sign-up",
    "api/v1/auth/login/": "sign-in",
    "api/v1/auth/2fa/verify/": "second sign-in step (signed challenge from login in the body)",
    "api/v1/auth/social/<str:provider>/": "sign-in with a Google or Apple ID token (verified server-side)",
    "api/v1/auth/social/providers/": "which sign-in buttons to show",
    "api/v1/auth/token/refresh/": "the refresh token in the body is the credential",
    "api/v1/auth/password/reset/": "forgot password",
    "api/v1/auth/password/reset/confirm/": "forgot password (token in body)",
    "api/v1/auth/email/verify/confirm/": "email confirmation (signed token in body)",
    "api/v1/moderation/suspension/": "suspended users can't sign in; credentials in body",
    "api/v1/moderation/suspension/appeal/": "suspended users can't sign in; credentials in body",
    "api/v1/languages/": "static list for the sign-up screen",
    "api/v1/legal/": "current Terms and Privacy Policy for the sign-up screen",
    "api/v1/downloads/<str:token>/": "signed, expiring link",
    "api/v1/exports/<str:token>/": "signed, expiring link",
    "api/v1/live/webhooks/livekit/": "called by LiveKit; signed with the API secret over a hash of the body",
    "api/v1/schema/": "staff-only in production (config/settings/prod.py)",
    "api/v1/docs/": "staff-only in production (config/settings/prod.py)",
}

SAMPLE = {"uuid": str(uuid.uuid4()), "int": "1", "str": "someone", "slug": "some-slug", "path": "x"}


def api_routes():
    def walk(patterns, prefix):
        for p in patterns:
            if isinstance(p, URLResolver):
                yield from walk(p.url_patterns, prefix + str(p.pattern))
            else:
                yield prefix + str(p.pattern), p

    return [(route, p) for route, p in walk(get_resolver().url_patterns, "") if route.startswith("api/v1/")]


def concrete(route):
    return "/" + re.sub(r"<(?:(\w+):)?\w+>", lambda m: SAMPLE[m.group(1) or "str"], route)


def test_public_allowlist_matches_the_code():
    open_routes = set()
    for route, pattern in api_routes():
        view = getattr(pattern.callback, "cls", None)
        perms = [c.__name__ for c in getattr(view, "permission_classes", [])]
        if not perms or "AllowAny" in perms:
            open_routes.add(route)
    assert open_routes == set(PUBLIC)


@pytest.mark.parametrize("method", ["get", "post", "patch", "delete"])
def test_every_other_route_rejects_anonymous_requests(anon, method):
    leaks = []
    for route, _ in api_routes():
        if route in PUBLIC:
            continue
        res = getattr(anon, method)(concrete(route))
        if res.status_code != 401:
            leaks.append(f"{method.upper()} {route} -> {res.status_code}")
    assert leaks == []
