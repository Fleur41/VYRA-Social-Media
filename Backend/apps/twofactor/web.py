"""
The admin's second step: after the Django admin login, staff enter an authenticator code (or set
one up, the first time). AdminGuardMiddleware sends every admin page here until it's done.
"""

from django.conf import settings
from django.shortcuts import redirect, render
from django.utils.http import url_has_allowed_host_and_scheme
from django.views.decorators.cache import never_cache
from django.views.decorators.csp import csp_override
from django.views.decorators.debug import sensitive_post_parameters
from django.views.decorators.http import require_http_methods

from apps.accounts.web import PAGE_CSP

from . import services

TEMPLATE = "twofactor/admin_code.html"


def _admin_root():
    return "/" + settings.ADMIN_URL


def _next(request):
    target = request.POST.get("next") or request.GET.get("next") or _admin_root()
    if not url_has_allowed_host_and_scheme(target, {request.get_host()}, require_https=request.is_secure()):
        return _admin_root()
    return target


def _group(secret):
    return " ".join(secret[i : i + 4] for i in range(0, len(secret), 4))


@never_cache
@csp_override(PAGE_CSP)
@sensitive_post_parameters("code")
@require_http_methods(["GET", "POST"])
def admin_two_factor(request):
    user = request.user
    if not (user.is_authenticated and user.is_staff):
        return redirect(f"{_admin_root()}login/?next={_admin_root()}")
    if services.passed(request):
        return redirect(_next(request))

    enabled = services.is_enabled(user)
    context = {"next": _next(request), "enabled": enabled, "admin_root": _admin_root()}
    if not enabled:
        secret, uri = services.pending_setup(user)
        context.update(secret=_group(secret), otpauth_uri=uri)
    if request.method == "GET":
        return render(request, TEMPLATE, context)

    code = request.POST.get("code", "")
    try:
        if enabled:
            ok = services.verify(user, code, request)
            codes = None
        else:
            codes = services.confirm_setup(user, code, request)
            ok = codes is not None
    except services.TooManyAttempts:
        context["error"] = "Too many wrong codes. Wait 15 minutes and try again."
        return render(request, TEMPLATE, context, status=429)
    if not ok:
        context["error"] = "That code isn't right. Check your phone's clock and try again."
        return render(request, TEMPLATE, context, status=400)
    services.mark_session(request)
    if codes:
        return render(request, "twofactor/admin_recovery.html", {"codes": codes, "next": context["next"]})
    return redirect(context["next"])
