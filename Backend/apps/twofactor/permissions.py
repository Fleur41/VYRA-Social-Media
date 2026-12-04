from rest_framework.permissions import BasePermission

from . import services

NEEDS_2FA = (
    "Staff and moderators need two-factor authentication: turn it on in Settings, then sign in again with a code."
)


class IsStaffWithTwoFactor(BasePermission):
    """Staff only, signed in with a second factor (when STAFF_REQUIRE_2FA). Used for the API schema."""

    message = "Staff only."

    def has_permission(self, request, view):
        user = request.user
        if not (user and user.is_authenticated and user.is_staff):
            return False
        if not services.staff_ok(request):
            self.message, self.code = NEEDS_2FA, "two_factor_required"
            return False
        return True
