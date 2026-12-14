"""
Public web pages behind links people open outside the app:
- deleting a VYRA account without the app (Google Play requires one). Same rule as in the app: the right
  login and password delete the account immediately. Suspended accounts can delete themselves too;
- confirming an email address, and choosing a new password from a reset email. Many mail apps don't open
  vyra:// links, so the emails can point here instead.
"""

import hashlib
import logging

from django.conf import settings
from django.contrib.auth import authenticate, get_user_model
from django.core.cache import cache
from django.shortcuts import render
from django.utils.csp import CSP
from django.views.decorators.cache import never_cache
from django.views.decorators.csp import csp_override
from django.views.decorators.debug import sensitive_post_parameters
from django.views.decorators.http import require_http_methods

from .forms import WebAccountDeleteForm, WebPasswordResetForm
from .serializers import user_for_reset
from .services import client_ip, delete_account, reset_password

logger = logging.getLogger(__name__)
User = get_user_model()

PAGE_CSP = {
    "default-src": [CSP.NONE],
    "style-src": [CSP.NONCE],
    "img-src": [CSP.SELF],
    "form-action": [CSP.SELF],
    "frame-ancestors": [CSP.NONE],
    "base-uri": [CSP.NONE],
}
WINDOW_SECONDS = 15 * 60
INVALID = "That login and password don't match an account."


def _verify(request, login, password):
    """The account for these credentials, active or suspended; otherwise None. Similar timing either way."""
    from apps.moderation.services import suspended_account

    login = login.strip().lower()
    username = login
    if "@" in login:
        username = User.objects.filter(email__iexact=login).values_list("username", flat=True).first() or login
    user = authenticate(request, username=username, password=password)
    if user is None:
        user, _ = suspended_account(login, password)
    return user


def _over_limit(request, login):
    """Count attempts per IP and per login; True once either is over WEB_DELETE_MAX_ATTEMPTS."""
    limit = settings.WEB_DELETE_MAX_ATTEMPTS
    login_key = hashlib.sha256(login.strip().lower().encode()).hexdigest()[:32]  # no raw emails in Redis
    over = False
    for key in (f"webdel:ip:{client_ip(request)}", f"webdel:login:{login_key}"):
        cache.add(key, 0, WINDOW_SECONDS)
        try:
            attempts = cache.incr(key)
        except ValueError:  # expired between add and incr
            cache.set(key, 1, WINDOW_SECONDS)
            attempts = 1
        over = over or attempts > limit
    return over


def _context(form):
    return {
        "form": form,
        "support_email": settings.SUPPORT_EMAIL,
        "backup_days": settings.BACKUP_RETENTION_DAYS,
        "log_days": settings.LOG_RETENTION_DAYS,
        "snapshot_days": settings.MODERATION_SNAPSHOT_RETENTION_DAYS,
    }


@never_cache
@csp_override(PAGE_CSP)
@sensitive_post_parameters("password")
@require_http_methods(["GET", "POST"])
def delete_account_page(request):
    if request.method == "GET":
        return render(request, "accounts/web/delete_account.html", _context(WebAccountDeleteForm()))

    form = WebAccountDeleteForm(request.POST)
    if not form.is_valid():
        return render(request, "accounts/web/delete_account.html", _context(form), status=400)
    login, password = form.cleaned_data["login"], form.cleaned_data["password"]
    if _over_limit(request, login):
        form.add_error(None, "Too many attempts. Wait 15 minutes and try again.")
        return render(request, "accounts/web/delete_account.html", _context(form), status=429)
    user = _verify(request, login, password)
    if user is None:
        form.add_error(None, INVALID)
        return render(request, "accounts/web/delete_account.html", _context(form), status=400)
    delete_account(user)
    logger.info("account_deleted_via_web")
    return render(request, "accounts/web/delete_account_done.html", _context(None))


@never_cache
@csp_override(PAGE_CSP)
@require_http_methods(["GET", "POST"])
def verify_email_page(request):
    """For links opened on a computer: a button (POST) confirms, so link scanners can't do it for you."""
    from .verification import confirm

    token = request.GET.get("token", "") if request.method == "GET" else request.POST.get("token", "")
    if request.method == "GET":
        return render(request, "accounts/web/verify_email.html", {"token": token, "done": False})
    user = confirm(token, request) if token else None
    status = 200 if user else 400
    return render(request, "accounts/web/verify_email.html", {"done": bool(user), "failed": not user}, status=status)


@never_cache
@csp_override(PAGE_CSP)
@sensitive_post_parameters("new_password", "again", "token")
@require_http_methods(["GET", "POST"])
def reset_password_page(request):
    """A new password from the reset email, for links opened outside the app."""
    template = "accounts/web/reset_password.html"
    source = request.GET if request.method == "GET" else request.POST
    uid, token = source.get("uid", ""), source.get("token", "")
    user = user_for_reset(uid, token) if uid and token else None
    if user is None:
        return render(request, template, {"failed": True}, status=400)
    if request.method == "GET":
        return render(request, template, {"form": WebPasswordResetForm(initial={"uid": uid, "token": token})})
    form = WebPasswordResetForm(request.POST, user=user)
    if not form.is_valid():
        return render(request, template, {"form": form}, status=400)
    reset_password(user, form.cleaned_data["new_password"], request)
    logger.info("password_reset_via_web")
    return render(request, template, {"done": True})
