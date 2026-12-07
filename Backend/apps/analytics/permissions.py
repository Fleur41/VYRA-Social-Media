from rest_framework.permissions import BasePermission

from apps.twofactor.permissions import NEEDS_2FA
from apps.twofactor.services import staff_ok


class CanViewAnalytics(BasePermission):
    """Staff, or anyone granted `analytics.view_dailymetric`, signed in with a second factor."""

    message = "Staff only."

    def has_permission(self, request, view):
        user = request.user
        if not (user and user.is_authenticated and (user.is_staff or user.has_perm("analytics.view_dailymetric"))):
            return False
        if not staff_ok(request):
            self.message, self.code = NEEDS_2FA, "two_factor_required"
            return False
        return True
