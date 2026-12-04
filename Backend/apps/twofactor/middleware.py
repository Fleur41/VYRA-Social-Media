import ipaddress

from django.conf import settings
from django.http import Http404
from django.shortcuts import redirect
from django.utils.http import urlencode

from common.net import client_ip

from . import services


def _networks():
    return [ipaddress.ip_network(n.strip(), strict=False) for n in settings.ADMIN_ALLOWED_NETWORKS if n.strip()]


def ip_allowed(ip):
    networks = _networks()
    if not networks:
        return True
    try:
        addr = ipaddress.ip_address(ip or "")
    except ValueError:
        return False
    return any(addr in net for net in networks)


class AdminGuardMiddleware:
    """
    Guards the Django admin:
    - with ADMIN_ALLOWED_NETWORKS set, other addresses get a plain 404 (the admin seems not to exist);
    - with STAFF_REQUIRE_2FA (default), signed-in staff are sent to the code page until they pass it.
    """

    def __init__(self, get_response):
        self.get_response = get_response

    def __call__(self, request):
        root = "/" + settings.ADMIN_URL
        if request.path.startswith(root):
            if not ip_allowed(client_ip(request)):
                raise Http404
            user = request.user
            exempt = request.path.startswith((f"{root}2fa/", f"{root}logout/", f"{root}login/"))
            if settings.STAFF_REQUIRE_2FA and not exempt and user.is_authenticated and user.is_staff:
                if not services.passed(request):
                    return redirect(f"{root}2fa/?{urlencode({'next': request.get_full_path()})}")
        return self.get_response(request)
