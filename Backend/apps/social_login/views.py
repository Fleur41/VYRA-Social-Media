from django.conf import settings
from drf_spectacular.utils import extend_schema
from rest_framework import status
from rest_framework.permissions import AllowAny
from rest_framework.response import Response
from rest_framework.views import APIView

from apps.accounts.models import SecurityEvent
from apps.accounts.serializers import AuthResponseSerializer
from apps.accounts.services import record_event
from apps.accounts.views import _auth_payload
from common.exceptions import error_response

from . import providers, services
from .models import SocialIdentity
from .serializers import (
    SocialIdentitySerializer,
    SocialLinkSerializer,
    SocialProvidersSerializer,
    SocialSignInSerializer,
)

PROVIDER_CHOICES = tuple(providers.PROVIDERS)


def _verify(provider, data):
    """(identity, None) or (None, error response)."""
    if provider not in PROVIDER_CHOICES:
        return None, error_response("not_found", "Unknown sign-in provider.", status.HTTP_404_NOT_FOUND)
    try:
        return providers.verify(provider, data["id_token"], data.get("nonce")), None
    except providers.ProviderUnavailable as exc:
        return None, error_response("provider_unavailable", str(exc), status.HTTP_503_SERVICE_UNAVAILABLE)
    except providers.InvalidToken as exc:
        return None, error_response("invalid_token", str(exc), status.HTTP_401_UNAUTHORIZED)


def _sign_in(request, user):
    """Same checks as password sign-in: suspensions, two-factor, then VYRA's own tokens."""
    if not user.is_active:
        from apps.moderation.services import active_suspension

        suspension = active_suspension(user)
        if suspension is not None:
            until = suspension.expires_at.isoformat() if suspension.expires_at else "until lifted"
            return error_response(
                "account_suspended",
                f"This account is suspended ({until}). See moderation/suspension/ for details and to appeal.",
                status.HTTP_403_FORBIDDEN,
            )
        return error_response("invalid_token", "This account can't sign in.", status.HTTP_401_UNAUTHORIZED)
    from apps.twofactor import services as two_factor

    if two_factor.is_enabled(user):
        return error_response(
            "two_factor_required",
            "Enter the code from your authenticator app.",
            status.HTTP_401_UNAUTHORIZED,
            {"challenge": two_factor.make_challenge(user), "expires_in": settings.TWO_FACTOR_CHALLENGE_SECONDS},
        )
    record_event(user, SecurityEvent.Type.LOGIN, request)
    _count_sign_in(request)
    return Response(_auth_payload(request, user))


def _count_sign_in(request):
    from apps.analytics.counters import count

    count("social_sign_ins", request.parser_context["kwargs"].get("provider", ""))


@extend_schema(tags=["auth"], responses={200: SocialProvidersSerializer})
class SocialProvidersView(APIView):
    """Which sign-in buttons the app should show (a provider is off until configured)."""

    permission_classes = [AllowAny]
    authentication_classes = []

    def get(self, request):
        return Response({p: providers.is_configured(p) for p in PROVIDER_CHOICES})


@extend_schema(
    tags=["auth"],
    request=SocialSignInSerializer,
    responses={200: AuthResponseSerializer, 201: AuthResponseSerializer},
    description=(
        "Sign in with a Google or Apple ID token. A linked account signs in (200; two-factor still applies). "
        "A new account needs `username`, `birth_date` and `accept_terms: true`; without them the answer is "
        "400 `signup_required` with `details.suggested_username`. If the email already has a VYRA account the "
        "answer is 409 `account_exists`: sign in with the password and link from `me/social-accounts/`. "
        "503 `provider_unavailable` when the provider isn't configured."
    ),
)
class SocialSignInView(APIView):
    permission_classes = [AllowAny]
    authentication_classes = []
    throttle_scope = "auth_login"

    def post(self, request, provider):
        ser = SocialSignInSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        data = ser.validated_data
        identity, error = _verify(provider, data)
        if error is not None:
            return error

        user = services.find_user(identity)
        if user is not None:
            return _sign_in(request, user)

        if not identity.email:
            return error_response(
                "email_required",
                "Share your email with VYRA to create an account.",
                status.HTTP_400_BAD_REQUEST,
            )
        try:
            services.check_new_account_allowed(identity)
        except services.AccountExists:
            return error_response(
                "account_exists",
                "An account with this email already exists. Sign in with your password, then link "
                f"{provider.title()} in Settings.",
                status.HTTP_409_CONFLICT,
            )
        missing = [f for f in ("username", "birth_date") if not data.get(f)]
        if missing or data.get("accept_terms") is not True:
            return error_response(
                "signup_required",
                "Choose a username, add your date of birth and accept the Terms to finish signing up.",
                status.HTTP_400_BAD_REQUEST,
                {
                    "missing": missing + ([] if data.get("accept_terms") is True else ["accept_terms"]),
                    "suggested_username": services.suggest_username(identity),
                    "email": identity.email,
                    "display_name": identity.name,
                },
            )
        from apps.legal.services import accept_current

        user = services.create_account(
            identity,
            username=data["username"],
            birth_date=data["birth_date"],
            display_name=data.get("display_name", ""),
            request=request,
        )
        accept_current(user, request)
        _count_sign_in(request)
        return Response(_auth_payload(request, user), status=status.HTTP_201_CREATED)


@extend_schema(tags=["auth"], responses={200: SocialIdentitySerializer(many=True)})
class MySocialAccountsView(APIView):
    """Google and Apple accounts linked to yours (for sign-in only; VYRA reads nothing else from them)."""

    def get(self, request):
        links = SocialIdentity.objects.filter(user=request.user).order_by("provider")
        return Response(SocialIdentitySerializer(links, many=True).data)


@extend_schema(tags=["auth"])
class MySocialAccountView(APIView):
    @extend_schema(request=SocialLinkSerializer, responses={201: SocialIdentitySerializer})
    def post(self, request, provider):
        """Link a Google or Apple account so you can sign in with it. 409 if it's linked to another account."""
        ser = SocialLinkSerializer(data=request.data)
        ser.is_valid(raise_exception=True)
        identity, error = _verify(provider, ser.validated_data)
        if error is not None:
            return error
        try:
            link = services.link(request.user, identity, request)
        except services.AlreadyLinked:
            return error_response(
                "already_linked",
                f"This {provider.title()} account is linked to another VYRA account, or you already linked one.",
                status.HTTP_409_CONFLICT,
            )
        return Response(SocialIdentitySerializer(link).data, status=status.HTTP_201_CREATED)

    @extend_schema(responses={204: None})
    def delete(self, request, provider):
        """Unlink. Refused (409) if it's your only way to sign in: set a password first."""
        try:
            removed = services.unlink(request.user, provider, request)
        except services.LastSignInMethod:
            return error_response(
                "last_sign_in_method",
                "Set a password before unlinking your only sign-in method.",
                status.HTTP_409_CONFLICT,
            )
        if not removed:
            return error_response("not_found", "Not linked.", status.HTTP_404_NOT_FOUND)
        return Response(status=status.HTTP_204_NO_CONTENT)
