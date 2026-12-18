import logging

from django.conf import settings
from django.contrib.auth import get_user_model
from django.contrib.auth.tokens import default_token_generator
from django.core.mail import send_mail
from django.shortcuts import get_object_or_404
from django.utils.encoding import force_bytes
from django.utils.http import urlsafe_base64_encode
from drf_spectacular.utils import OpenApiParameter, extend_schema
from rest_framework import generics, serializers, status
from rest_framework.exceptions import NotFound, ValidationError
from rest_framework.pagination import CursorPagination
from rest_framework.permissions import AllowAny
from rest_framework.response import Response
from rest_framework.views import APIView
from rest_framework_simplejwt.exceptions import TokenError
from rest_framework_simplejwt.tokens import RefreshToken
from rest_framework_simplejwt.views import TokenRefreshView

from common.exceptions import error_response
from common.validators import strip_image_metadata, validate_image_file

from . import services
from .models import SecurityEvent, UserSettings
from .selectors import search_users, with_profile_counts
from .serializers import (
    AccountDeleteSerializer,
    AuthResponseSerializer,
    AvatarSerializer,
    EmailChangeSerializer,
    EmailStateSerializer,
    EmailVerifyConfirmSerializer,
    LoginSerializer,
    LoginSessionSerializer,
    MeSerializer,
    PasswordChangeSerializer,
    PasswordResetConfirmSerializer,
    PasswordResetRequestSerializer,
    ProfileSerializer,
    RefreshTokenSerializer,
    RegisterSerializer,
    SecurityEventSerializer,
    TokenPairSerializer,
    UserSettingsSerializer,
    UserSummarySerializer,
)

logger = logging.getLogger(__name__)
User = get_user_model()


def _me(request):
    return with_profile_counts(User.objects.filter(pk=request.user.pk)).get()


def _current_session(request):
    from .models import LoginSession
    from .sessions import SESSION_CLAIM

    sid = request.auth.get(SESSION_CLAIM) if request.auth is not None else None
    return LoginSession.objects.filter(pk=sid, user=request.user).first() if sid else None


def _revoke_current_session(request):
    from . import sessions

    current = _current_session(request)
    if current is not None:
        sessions.revoke(current)


def _sid(tokens):
    from .sessions import SESSION_CLAIM

    return RefreshToken(tokens["refresh"]).get(SESSION_CLAIM)


def _auth_payload(request, user, mfa=False):
    user = with_profile_counts(User.objects.filter(pk=user.pk)).get()
    tokens = services.issue_tokens(user, request, mfa=mfa)
    return {"user": MeSerializer(user, context={"request": request}).data, "tokens": tokens}


# ---------------------------------------------------------------------------
# Auth
# ---------------------------------------------------------------------------
@extend_schema(tags=["auth"], request=RegisterSerializer, responses={201: AuthResponseSerializer})
class RegisterView(APIView):
    permission_classes = [AllowAny]
    authentication_classes = []
    throttle_scope = "auth_register"

    def post(self, request):
        from apps.legal.services import accept_current

        ser = RegisterSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        data = dict(ser.validated_data)
        data.pop("accept_terms")
        user = services.register_user(**data, request=request)
        accept_current(user, request)
        return Response(_auth_payload(request, user), status=status.HTTP_201_CREATED)


@extend_schema(
    tags=["auth"],
    request=LoginSerializer,
    responses={200: AuthResponseSerializer},
    description=(
        "With two-factor authentication on, a correct password returns 401 `two_factor_required` with "
        "`details.challenge`; send it with the code to `auth/2fa/verify/`."
    ),
)
class LoginView(APIView):
    permission_classes = [AllowAny]
    authentication_classes = []
    throttle_scope = "auth_login"

    def post(self, request):
        ser = LoginSerializer(data=request.data, context={"request": request})
        if not ser.is_valid():
            login = str(request.data.get("login", "")).strip().lower()
            target = (
                User.objects.filter(username__iexact=login).first() or User.objects.filter(email__iexact=login).first()
            )
            if target:
                services.record_event(target, SecurityEvent.Type.LOGIN_FAILED, request)
            # Return (not raise) so ATOMIC_REQUESTS keeps the audit row.
            return error_response(
                "validation_error", "One or more fields are invalid.", status.HTTP_400_BAD_REQUEST, ser.errors
            )
        user = ser.validated_data["user"]
        from apps.twofactor import services as two_factor

        if two_factor.is_enabled(user):
            # Password is right; the session starts only after the code (auth/2fa/verify/).
            return error_response(
                "two_factor_required",
                "Enter the code from your authenticator app.",
                status.HTTP_401_UNAUTHORIZED,
                {"challenge": two_factor.make_challenge(user), "expires_in": settings.TWO_FACTOR_CHALLENGE_SECONDS},
            )
        services.record_event(user, SecurityEvent.Type.LOGIN, request)
        return Response(_auth_payload(request, user))


@extend_schema(tags=["auth"], request=RefreshTokenSerializer, responses={200: TokenPairSerializer})
class RefreshView(TokenRefreshView):
    """Exchange a refresh token for a new access + refresh pair (old refresh is revoked)."""

    throttle_scope = "auth_login"

    def post(self, request, *args, **kwargs):
        from rest_framework_simplejwt.exceptions import InvalidToken

        from . import sessions

        try:
            sid = RefreshToken(request.data.get("refresh", "")).get(sessions.SESSION_CLAIM)
        except TokenError:
            sid = None  # the parent reports the bad token
        if sid and sessions.touch(sid, request) is None:
            raise InvalidToken("This device was signed out.")
        return super().post(request, *args, **kwargs)


@extend_schema(tags=["auth"], request=RefreshTokenSerializer, responses={204: None})
class LogoutView(APIView):
    """Revoke the refresh token for this device."""

    def post(self, request):
        ser = RefreshTokenSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        try:
            token = RefreshToken(ser.validated_data["refresh"])
            if str(token.get("user_id")) != str(request.user.pk):
                raise TokenError("Token does not belong to this user.")
            token.blacklist()
        except TokenError:
            pass  # already invalid/expired — logout is still successful for the client
        _revoke_current_session(request)
        services.record_event(request.user, SecurityEvent.Type.LOGOUT, request)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["auth"], request=None, responses={204: None})
class LogoutAllView(APIView):
    """Sign out of every device: revokes all refresh tokens and live access tokens."""

    def post(self, request):
        services.revoke_all_sessions(request.user)
        services.record_event(request.user, SecurityEvent.Type.LOGOUT_ALL, request)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["auth"], request=PasswordChangeSerializer, responses={200: TokenPairSerializer})
class PasswordChangeView(APIView):
    """Changes the password, signs out other devices, returns fresh tokens for this one."""

    def post(self, request):
        ser = PasswordChangeSerializer(data=request.data, context={"request": request})
        ser.is_valid(raise_exception=True)
        current = _current_session(request)
        services.change_password(request.user, ser.validated_data["new_password"], request)
        # This device stays signed in, as a fresh session with the same device details.
        mfa = bool(request.auth and request.auth.get("mfa"))
        tokens = services.issue_tokens(request.user, request, mfa=mfa)
        if current is not None:
            from .models import LoginSession

            LoginSession.objects.filter(pk=_sid(tokens)).update(
                device_name=current.device_name, platform=current.platform, app_version=current.app_version
            )
        return Response(tokens)


@extend_schema(tags=["auth"], request=PasswordResetRequestSerializer, responses={202: None})
class PasswordResetRequestView(APIView):
    """Always returns 202 so the endpoint can't be used to discover accounts."""

    permission_classes = [AllowAny]
    authentication_classes = []
    throttle_scope = "password_reset"

    def post(self, request):
        ser = PasswordResetRequestSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        user = User.objects.filter(email__iexact=ser.validated_data["email"], is_active=True).first()
        if user:
            uid = urlsafe_base64_encode(force_bytes(user.pk))
            token = default_token_generator.make_token(user)
            link = f"{settings.PASSWORD_RESET_URL}?uid={uid}&token={token}"
            send_mail(
                subject="Reset your VYRA password",
                message=f"Hi {user.username},\n\nUse this link to reset your password (valid for 1 hour):\n{link}\n\n"
                "If you didn't ask for this, you can ignore this email.",
                from_email=None,
                recipient_list=[user.email],
            )
            services.record_event(user, SecurityEvent.Type.PASSWORD_RESET_REQUESTED, request)
        return Response(status=status.HTTP_202_ACCEPTED)


@extend_schema(tags=["auth"], request=PasswordResetConfirmSerializer, responses={204: None})
class PasswordResetConfirmView(APIView):
    permission_classes = [AllowAny]
    authentication_classes = []
    throttle_scope = "password_reset"

    def post(self, request):
        ser = PasswordResetConfirmSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        services.reset_password(ser.validated_data["user"], ser.validated_data["new_password"], request)
        return Response(status=status.HTTP_204_NO_CONTENT)


# ---------------------------------------------------------------------------
# Current account
# ---------------------------------------------------------------------------
@extend_schema(tags=["account"])
class MeView(APIView):
    @extend_schema(responses=MeSerializer)
    def get(self, request):
        return Response(MeSerializer(_me(request), context={"request": request}).data)

    @extend_schema(request=MeSerializer, responses=MeSerializer)
    def patch(self, request):
        user = request.user
        ser = MeSerializer(user, data=request.data, partial=True, context={"request": request})
        ser.is_valid(raise_exception=True)
        data = dict(ser.validated_data)
        is_private = data.pop("is_private", None)
        for key, value in data.items():
            setattr(user, key, value)
        user.save()
        if is_private is not None:
            services.set_privacy(user, is_private, request)
        return Response(MeSerializer(_me(request), context={"request": request}).data)


@extend_schema(tags=["account"])
class AvatarView(APIView):
    throttle_scope = "uploads"

    @extend_schema(request={"multipart/form-data": AvatarSerializer}, responses=MeSerializer)
    def put(self, request):
        ser = AvatarSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        file = ser.validated_data["avatar"]
        from django.core.exceptions import ValidationError as DjangoValidationError

        try:
            validate_image_file(file)
        except DjangoValidationError as exc:
            raise serializers.ValidationError({"avatar": exc.messages}) from exc
        clean, _, _ = strip_image_metadata(file)
        user = request.user
        if user.avatar:
            user.avatar.delete(save=False)
        user.avatar.save(clean.name, clean, save=True)
        return Response(MeSerializer(_me(request), context={"request": request}).data)

    @extend_schema(responses={204: None})
    def delete(self, request):
        if request.user.avatar:
            request.user.avatar.delete(save=True)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["account"])
class SettingsView(generics.RetrieveUpdateAPIView):
    serializer_class = UserSettingsSerializer
    http_method_names = ["get", "patch", "head", "options"]

    def get_object(self):
        obj, _ = UserSettings.objects.get_or_create(user=self.request.user)
        return obj


@extend_schema(tags=["account"], request=AccountDeleteSerializer, responses={204: None})
class AccountDeleteView(APIView):
    """Permanently delete the account after password confirmation."""

    def post(self, request):
        ser = AccountDeleteSerializer(data=request.data, context={"request": request})
        ser.is_valid(raise_exception=True)
        services.delete_account(request.user)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["account"], responses=SecurityEventSerializer(many=True))
class SecurityEventListView(generics.ListAPIView):
    queryset = SecurityEvent.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = SecurityEventSerializer

    def get_queryset(self):
        return SecurityEvent.objects.filter(user=self.request.user)


# ---------------------------------------------------------------------------
# Public profiles
# ---------------------------------------------------------------------------
class UsernamePagination(CursorPagination):
    ordering = ("username",)
    page_size = 20
    page_size_query_param = "page_size"
    max_page_size = 50


@extend_schema(
    tags=["users"],
    parameters=[OpenApiParameter("search", str, description="Match username or display name")],
)
class UserSearchView(generics.ListAPIView):
    queryset = User.objects.none()  # schema hint; real queryset in get_queryset()
    serializer_class = UserSummarySerializer
    pagination_class = UsernamePagination

    def get_queryset(self):
        return search_users(self.request.user, self.request.query_params.get("search"))


@extend_schema(tags=["users"], responses=ProfileSerializer)
class ProfileView(generics.RetrieveAPIView):
    serializer_class = ProfileSerializer

    def get_object(self):
        from apps.social_graph.selectors import has_blocked

        user = get_object_or_404(
            with_profile_counts(User.objects.filter(is_active=True)), username__iexact=self.kwargs["username"]
        )
        if has_blocked(user, self.request.user):
            # Accounts that blocked you appear not to exist.
            from rest_framework.exceptions import NotFound

            raise NotFound("User not found.")
        return user


# ---------------------------------------------------------------------------
# Where you're signed in
# ---------------------------------------------------------------------------
@extend_schema(tags=["account"], responses=LoginSessionSerializer(many=True))
class SessionListView(APIView):
    """Devices signed in to your account, most recently used first. Name devices with the X-Device-Name header."""

    def get(self, request):
        from . import sessions

        current = request.auth.get(sessions.SESSION_CLAIM) if request.auth is not None else None
        data = LoginSessionSerializer(sessions.active_for(request.user), many=True, context={"current_sid": current})
        return Response(data.data)


@extend_schema(tags=["account"], responses={204: None})
class SessionDetailView(APIView):
    """Sign one device out. Refresh stops at once; its access token stops within a minute or two."""

    def delete(self, request, session_id):
        from . import sessions
        from .models import LoginSession

        session = get_object_or_404(LoginSession, pk=session_id, user=request.user, revoked_at__isnull=True)
        sessions.revoke(session)
        services.record_event(request.user, SecurityEvent.Type.SESSION_REVOKED, request)
        return Response(status=status.HTTP_204_NO_CONTENT)


# ---------------------------------------------------------------------------
# Email verification
# ---------------------------------------------------------------------------
@extend_schema(tags=["auth"], request=None, responses={202: None, 204: None})
class EmailVerifySendView(APIView):
    """Email a confirmation link (also sent at sign-up). 204 if already verified."""

    throttle_scope = "email_verify"

    def post(self, request):
        from . import verification

        if request.user.email_verified:
            return Response(status=status.HTTP_204_NO_CONTENT)
        verification.send(request.user)
        return Response(status=status.HTTP_202_ACCEPTED)


@extend_schema(tags=["auth"], request=EmailVerifyConfirmSerializer, responses={204: None})
class EmailVerifyConfirmView(APIView):
    """Confirm with the token from the link (the app opens EMAIL_VERIFY_URL?token=...)."""

    permission_classes = [AllowAny]
    authentication_classes = []
    throttle_scope = "email_verify"

    def post(self, request):
        from . import verification

        ser = EmailVerifyConfirmSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        if verification.confirm(ser.validated_data["token"], request) is None:
            raise ValidationError({"token": ["This link is invalid or has expired. Ask for a new one in the app."]})
        return Response(status=status.HTTP_204_NO_CONTENT)


def _email_state(user):
    from . import email_change

    change = email_change.pending(user)
    waiting = {"email": change.email, "expires_at": email_change.expires_at(change)} if change else None
    state = {"email": user.email, "email_verified": user.email_verified, "pending": waiting}
    return EmailStateSerializer(state).data


@extend_schema(tags=["account"])
class EmailView(APIView):
    """Your email address, and changing it. The new one takes over once the link sent to it is opened."""

    def get_throttles(self):
        self.throttle_scope = "email_change" if self.request.method == "POST" else None
        return super().get_throttles()

    @extend_schema(responses=EmailStateSerializer)
    def get(self, request):
        return Response(_email_state(request.user))

    @extend_schema(request=EmailChangeSerializer, responses={202: EmailStateSerializer})
    def post(self, request):
        from . import email_change

        ser = EmailChangeSerializer(data=request.data, context={"request": request})
        ser.is_valid(raise_exception=True)
        email_change.request_change(request.user, ser.validated_data["email"], request)
        return Response(_email_state(request.user), status=status.HTTP_202_ACCEPTED)

    @extend_schema(responses={204: None})
    def delete(self, request):
        """Forget the new address: its link stops working."""
        from . import email_change

        email_change.cancel(request.user)
        return Response(status=status.HTTP_204_NO_CONTENT)


@extend_schema(tags=["account"], request=None, responses={202: EmailStateSerializer})
class EmailResendView(APIView):
    """Send the link to the new address again. 404 when no change is waiting."""

    throttle_scope = "email_verify"

    def post(self, request):
        from . import email_change

        if email_change.resend(request.user) is None:
            raise NotFound("No email change is waiting. Enter the new address again.")
        return Response(_email_state(request.user), status=status.HTTP_202_ACCEPTED)
