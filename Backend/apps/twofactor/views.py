from django.conf import settings
from drf_spectacular.utils import extend_schema
from rest_framework import status
from rest_framework.permissions import AllowAny
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.accounts.serializers import AuthResponseSerializer
from common.exceptions import Conflict, error_response

from . import services
from .serializers import (
    CodeSerializer,
    ConfirmResponseSerializer,
    DisableSerializer,
    PasswordSerializer,
    RecoveryCodesSerializer,
    SetupSerializer,
    TwoFactorStatusSerializer,
    VerifySerializer,
)

WRONG_CODE = "That code isn't right. Check your authenticator app's clock and try again."
TOO_MANY = "Too many wrong codes. Wait 15 minutes and try again."


def _too_many():
    return error_response("too_many_attempts", TOO_MANY, status.HTTP_429_TOO_MANY_REQUESTS)


def _wrong_code():
    # Returned, not raised, so ATOMIC_REQUESTS keeps the failed-attempt audit row.
    return error_response("invalid_code", WRONG_CODE, status.HTTP_400_BAD_REQUEST, {"code": [WRONG_CODE]})


def _wrong_password():
    msg = "Password is incorrect."
    return error_response("validation_error", msg, status.HTTP_400_BAD_REQUEST, {"password": [msg]})


def _status(user):
    device = services.confirmed_device(user)
    return {
        "enabled": device is not None,
        "required": services.is_privileged(user),
        "confirmed_at": device.confirmed_at if device else None,
        "recovery_codes_left": services.recovery_codes_left(user) if device else 0,
    }


@extend_schema(tags=["two-factor"], responses=TwoFactorStatusSerializer)
class TwoFactorStatusView(APIView):
    def get(self, request):
        return Response(TwoFactorStatusSerializer(_status(request.user)).data)


@extend_schema(tags=["two-factor"], request=PasswordSerializer, responses=SetupSerializer)
class TwoFactorSetupView(APIView):
    """Start setup (re-enter your password): returns a new key to add to an authenticator app."""

    throttle_scope = "auth_login"

    def post(self, request):
        ser = PasswordSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        if not request.user.check_password(ser.validated_data["password"]):
            return _wrong_password()
        setup = services.pending_setup(request.user, restart=True)
        if setup is None:
            raise Conflict("Two-factor authentication is already on.")
        secret, uri = setup
        return Response({"secret": secret, "otpauth_uri": uri})


@extend_schema(tags=["two-factor"], request=CodeSerializer, responses=ConfirmResponseSerializer)
class TwoFactorConfirmView(APIView):
    """
    The first code from the app turns 2FA on. Returns recovery codes (shown only now) and new tokens
    for this device that count as two-factor, so staff can use staff tools right away.
    """

    throttle_scope = "auth_login"

    def post(self, request):
        from apps.accounts.models import LoginSession
        from apps.accounts.services import issue_tokens
        from apps.accounts.sessions import SESSION_CLAIM

        ser = CodeSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        if services.is_enabled(request.user):
            raise Conflict("Two-factor authentication is already on.")
        try:
            codes = services.confirm_setup(request.user, ser.validated_data["code"], request)
        except services.TooManyAttempts:
            return _too_many()
        if codes is None:
            return _wrong_code()
        sid = request.auth.get(SESSION_CLAIM) if request.auth is not None else None
        session = LoginSession.objects.filter(pk=sid, user=request.user, revoked_at__isnull=True).first()
        tokens = issue_tokens(request.user, request, session=session, mfa=True)
        return Response({"recovery_codes": codes, **tokens})


@extend_schema(tags=["two-factor"], request=DisableSerializer, responses={204: None})
class TwoFactorDisableView(APIView):
    """Turn 2FA off: needs your password and a current code (or a recovery code)."""

    throttle_scope = "auth_login"

    def post(self, request):
        ser = DisableSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        if not services.is_enabled(request.user):
            raise Conflict("Two-factor authentication is already off.")
        if not request.user.check_password(ser.validated_data["password"]):
            return _wrong_password()
        try:
            if not services.verify(request.user, ser.validated_data["code"], request):
                return _wrong_code()
        except services.TooManyAttempts:
            return _too_many()
        services.disable(request.user, request)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["two-factor"], request=CodeSerializer, responses=RecoveryCodesSerializer)
class RecoveryCodesView(APIView):
    """New recovery codes (the old ones stop working). Needs a current authenticator code."""

    throttle_scope = "auth_login"

    def post(self, request):
        ser = CodeSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        if not services.is_enabled(request.user):
            raise Conflict("Two-factor authentication is off.")
        if not ser.validated_data["code"].strip().replace(" ", "").isdigit():
            return _wrong_code()  # a recovery code can't mint new recovery codes
        try:
            if not services.verify(request.user, ser.validated_data["code"], request):
                return _wrong_code()
        except services.TooManyAttempts:
            return _too_many()
        return Response({"recovery_codes": services.regenerate_recovery_codes(request.user)})


@extend_schema(tags=["auth"], request=VerifySerializer, responses=AuthResponseSerializer)
class TwoFactorVerifyView(APIView):
    """Second sign-in step: the challenge from `auth/login/` plus a code (or a recovery code)."""

    permission_classes = [AllowAny]
    authentication_classes = []
    throttle_scope = "auth_login"

    def post(self, request):
        from apps.accounts.models import SecurityEvent
        from apps.accounts.services import record_event
        from apps.accounts.views import _auth_payload

        ser = VerifySerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        user = services.read_challenge(ser.validated_data["challenge"])
        if user is None or not services.is_enabled(user):
            return error_response(
                "challenge_expired",
                f"Sign in again: the code step lasts {settings.TWO_FACTOR_CHALLENGE_SECONDS // 60} minutes.",
                status.HTTP_400_BAD_REQUEST,
            )
        try:
            if not services.verify(user, ser.validated_data["code"], request):
                return _wrong_code()
        except services.TooManyAttempts:
            return _too_many()
        record_event(user, SecurityEvent.Type.LOGIN, request)
        return Response(_auth_payload(request, user, mfa=True))
