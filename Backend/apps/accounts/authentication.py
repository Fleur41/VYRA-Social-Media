from rest_framework_simplejwt.authentication import JWTAuthentication
from rest_framework_simplejwt.exceptions import AuthenticationFailed

SESSION_VERSION_CLAIM = "sv"


class VyraJWTAuthentication(JWTAuthentication):
    """
    JWT auth with server-side revocation of access tokens: a token whose
    session-version claim doesn't match `user.session_version` (bumped on
    logout-all / password change) is rejected even if it hasn't expired.
    """

    def get_user(self, validated_token):
        from .sessions import SESSION_CLAIM, is_revoked

        user = super().get_user(validated_token)
        if validated_token.get(SESSION_VERSION_CLAIM) != user.session_version:
            raise AuthenticationFailed("Session has been revoked.", code="session_revoked")
        sid = validated_token.get(SESSION_CLAIM)
        if sid and is_revoked(sid):  # this one device was signed out
            raise AuthenticationFailed("Session has been revoked.", code="session_revoked")
        return user
