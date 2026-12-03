from rest_framework.permissions import BasePermission


class IsModerator(BasePermission):
    """VYRA staff, or anyone granted the `moderation.review_report` permission."""

    message = "Moderators only."

    def has_permission(self, request, view):
        user = request.user
        return bool(user and user.is_authenticated and (user.is_staff or user.has_perm("moderation.review_report")))
