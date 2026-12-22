from django.contrib.auth import authenticate, get_user_model, password_validation
from django.contrib.auth.tokens import default_token_generator
from django.core.exceptions import ValidationError as DjangoValidationError
from django.utils.encoding import force_str
from django.utils.http import urlsafe_base64_decode
from drf_spectacular.utils import extend_schema_field
from rest_framework import serializers

from apps.social_graph.selectors import FOLLOW_STATES
from common.fields import MediaURLField

from .age import age_group, validate_birth_date
from .models import LoginSession, UserSettings, username_validator

User = get_user_model()


class UserSummarySerializer(serializers.ModelSerializer):
    """Compact user shape embedded in posts, comments, notifications and lists."""

    avatar_url = MediaURLField(source="avatar")

    class Meta:
        model = User
        fields = ("id", "username", "display_name", "avatar_url", "is_verified")
        read_only_fields = fields


class RelationshipSerializer(serializers.Serializer):
    follow_status = serializers.ChoiceField(choices=FOLLOW_STATES)
    follows_you = serializers.BooleanField()
    is_blocked = serializers.BooleanField()
    is_muted = serializers.BooleanField()
    is_restricted = serializers.BooleanField(help_text="You restricted them. They are never told")
    is_close_friend = serializers.BooleanField()
    is_story_hidden = serializers.BooleanField(help_text="You hide your stories from them. They are never told")


class ProfileSerializer(serializers.ModelSerializer):
    """Public profile as seen by the requesting user."""

    avatar_url = MediaURLField(source="avatar")
    posts_count = serializers.IntegerField(read_only=True)
    followers_count = serializers.IntegerField(read_only=True)
    following_count = serializers.IntegerField(read_only=True)
    relationship = serializers.SerializerMethodField()
    can_view_content = serializers.SerializerMethodField()

    class Meta:
        model = User
        fields = (
            "id",
            "username",
            "display_name",
            "avatar_url",
            "is_verified",
            "bio",
            "website",
            "location",
            "is_private",
            "posts_count",
            "followers_count",
            "following_count",
            "relationship",
            "can_view_content",
        )
        read_only_fields = fields

    @extend_schema_field(RelationshipSerializer(allow_null=True))
    def get_relationship(self, obj):
        from apps.social_graph import selectors as sg

        viewer = self.context["request"].user
        if viewer.pk == obj.pk:
            return None
        return {
            "follow_status": sg.follow_status(viewer, obj),
            "follows_you": sg.is_following(obj, viewer),
            "is_blocked": sg.has_blocked(viewer, obj),
            "is_muted": sg.is_muted(viewer, obj),
            "is_restricted": sg.has_restricted(viewer, obj),
            "is_close_friend": sg.is_close_friend(viewer, obj),
            "is_story_hidden": sg.hides_story_from(viewer, obj),
        }

    def get_can_view_content(self, obj) -> bool:
        from apps.social_graph.selectors import can_view_profile_content

        return can_view_profile_content(self.context["request"].user, obj)


class MeSerializer(serializers.ModelSerializer):
    avatar_url = MediaURLField(source="avatar")
    posts_count = serializers.IntegerField(read_only=True)
    followers_count = serializers.IntegerField(read_only=True)
    following_count = serializers.IntegerField(read_only=True)

    class Meta:
        model = User
        fields = (
            "id",
            "username",
            "email",
            "email_verified",
            "display_name",
            "avatar_url",
            "is_verified",
            "bio",
            "website",
            "location",
            "is_private",
            "posts_count",
            "followers_count",
            "following_count",
            "date_joined",
            "birth_date",
            "age_group",
            "has_password",
        )
        read_only_fields = (
            "id",
            "email",
            "email_verified",
            "avatar_url",
            "is_verified",
            "date_joined",
            "age_group",
            "has_password",
        )
        extra_kwargs = {
            "birth_date": {"write_only": True, "required": False},
            # validate_username does all the checks, after lowercasing and with a clearer message.
            "username": {"validators": []},
        }

    age_group = serializers.SerializerMethodField(help_text="teen, adult or unknown (no birth date yet)")
    has_password = serializers.SerializerMethodField(
        help_text="False for accounts made with Google or Apple until they set a password (password/change/)"
    )

    def get_has_password(self, obj) -> bool:
        return obj.has_usable_password()

    def get_age_group(self, obj) -> str:
        return age_group(obj)

    def validate_birth_date(self, value):
        """Accounts from before age collection can add a birth date once; changing it needs support."""
        if self.instance is not None and self.instance.birth_date is not None:
            raise serializers.ValidationError("Your date of birth is already set. Contact support to correct it.")
        try:
            validate_birth_date(value)
        except ValueError as exc:
            raise serializers.ValidationError(str(exc)) from None
        return value

    def validate_username(self, value):
        value = value.strip().lower()
        username_validator(value)
        if User.objects.filter(username__iexact=value).exclude(pk=self.instance.pk).exists():
            raise serializers.ValidationError("This username is taken.")
        return value


class AvatarSerializer(serializers.Serializer):
    avatar = serializers.ImageField()


class UserSettingsSerializer(serializers.ModelSerializer):
    interests = serializers.ListField(child=serializers.CharField(max_length=50), max_length=30, required=False)

    class Meta:
        model = UserSettings
        exclude = ("id", "user")
        read_only_fields = ("updated_at", "recommendations_reset_at")


class RegisterSerializer(serializers.Serializer):
    username = serializers.CharField(max_length=30)
    email = serializers.EmailField()
    password = serializers.CharField(write_only=True, style={"input_type": "password"})
    display_name = serializers.CharField(max_length=50, required=False, allow_blank=True, default="")
    birth_date = serializers.DateField(help_text="Used only for age rules; never shown to others.")
    accept_terms = serializers.BooleanField(
        help_text="Must be true: agrees to the current Terms, Privacy Policy and Community Guidelines (GET legal/)"
    )

    def validate_accept_terms(self, value):
        if value is not True:
            raise serializers.ValidationError("You need to accept the Terms and Privacy Policy to create an account.")
        return value

    def validate_birth_date(self, value):
        try:
            validate_birth_date(value)
        except ValueError as exc:
            raise serializers.ValidationError(str(exc)) from None
        return value

    def validate_username(self, value):
        value = value.strip().lower()
        username_validator(value)
        if User.objects.filter(username__iexact=value).exists():
            raise serializers.ValidationError("This username is taken.")
        return value

    def validate_email(self, value):
        value = value.strip().lower()
        if User.objects.filter(email__iexact=value).exists():
            raise serializers.ValidationError("An account with this email already exists.")
        return value

    def validate(self, attrs):
        candidate = User(username=attrs["username"], email=attrs["email"], display_name=attrs.get("display_name", ""))
        password_validation.validate_password(attrs["password"], user=candidate)
        return attrs


def _raise_if_suspended(login, password):
    """With the right password, a suspended person learns they're suspended (and where to appeal)."""
    from rest_framework.exceptions import PermissionDenied

    from apps.moderation.services import suspended_account

    user, suspension = suspended_account(login, password)
    if user is not None:
        until = suspension.expires_at.isoformat() if suspension.expires_at else "until lifted"
        raise PermissionDenied(
            f"This account is suspended ({until}). See moderation/suspension/ for details and to appeal.",
            code="account_suspended",
        )


class LoginSerializer(serializers.Serializer):
    login = serializers.CharField(help_text="Username or email")
    password = serializers.CharField(write_only=True, style={"input_type": "password"})

    def validate(self, attrs):
        login = attrs["login"].strip().lower()
        username = login
        if "@" in login:
            username = User.objects.filter(email__iexact=login).values_list("username", flat=True).first() or login
        user = authenticate(self.context.get("request"), username=username, password=attrs["password"])
        if user is None:
            _raise_if_suspended(login, attrs["password"])
            # Same message whether the account exists or not.
            raise serializers.ValidationError({"detail": "Invalid login or password."}, code="invalid_credentials")
        attrs["user"] = user
        return attrs


class EmailVerifyConfirmSerializer(serializers.Serializer):
    token = serializers.CharField(max_length=500)


class PendingEmailSerializer(serializers.Serializer):
    email = serializers.EmailField()
    expires_at = serializers.DateTimeField()


class EmailStateSerializer(serializers.Serializer):
    email = serializers.EmailField()
    email_verified = serializers.BooleanField()
    pending = PendingEmailSerializer(allow_null=True, help_text="A new address waiting for its link to be opened")


class EmailChangeSerializer(serializers.Serializer):
    email = serializers.EmailField(max_length=254)
    password = serializers.CharField(write_only=True, style={"input_type": "password"})

    def validate_password(self, value):
        if not self.context["request"].user.check_password(value):
            raise serializers.ValidationError("Password is incorrect.")
        return value

    def validate(self, attrs):
        # After the password, so a stolen session alone can't try out addresses.
        email = attrs["email"].strip().lower()
        if email == self.context["request"].user.email.lower():
            raise serializers.ValidationError({"email": ["This is already your email."]})
        if User.objects.filter(email__iexact=email).exists():
            raise serializers.ValidationError({"email": ["An account with this email already exists."]})
        return {**attrs, "email": email}


class LoginSessionSerializer(serializers.ModelSerializer):
    is_current = serializers.SerializerMethodField(help_text="The device making this request")

    class Meta:
        model = LoginSession
        fields = (
            "id",
            "device_name",
            "platform",
            "app_version",
            "ip_address",
            "created_at",
            "last_seen_at",
            "is_current",
        )
        read_only_fields = fields

    def get_is_current(self, obj) -> bool:
        return str(obj.pk) == str(self.context.get("current_sid"))


class TokenPairSerializer(serializers.Serializer):
    access = serializers.CharField()
    refresh = serializers.CharField()


class AuthResponseSerializer(serializers.Serializer):
    user = MeSerializer()
    tokens = TokenPairSerializer()


class RefreshTokenSerializer(serializers.Serializer):
    refresh = serializers.CharField()


class PasswordChangeSerializer(serializers.Serializer):
    current_password = serializers.CharField(
        write_only=True,
        required=False,
        help_text="Required, except for accounts made with Google or Apple setting their first password",
    )
    new_password = serializers.CharField(write_only=True)

    def validate(self, attrs):
        user = self.context["request"].user
        # Accounts created with Google or Apple have no password until they set one here.
        if user.has_usable_password() and not user.check_password(attrs.get("current_password", "")):
            raise serializers.ValidationError({"current_password": ["Current password is incorrect."]})
        password_validation.validate_password(attrs["new_password"], user=self.context["request"].user)
        return attrs


class PasswordResetRequestSerializer(serializers.Serializer):
    email = serializers.EmailField()


def user_for_reset(uid, token):
    """The account a password-reset link is for, or None if it's wrong, used or expired."""
    try:
        user_id = force_str(urlsafe_base64_decode(uid))
        user = User.objects.get(pk=user_id, is_active=True)
    except (ValueError, TypeError, OverflowError, User.DoesNotExist, DjangoValidationError):
        return None
    return user if default_token_generator.check_token(user, token) else None


class PasswordResetConfirmSerializer(serializers.Serializer):
    uid = serializers.CharField()
    token = serializers.CharField()
    new_password = serializers.CharField(write_only=True)

    def validate(self, attrs):
        user = user_for_reset(attrs["uid"], attrs["token"])
        if user is None:
            raise serializers.ValidationError({"token": ["This reset link is invalid or has expired."]})
        password_validation.validate_password(attrs["new_password"], user=user)
        attrs["user"] = user
        return attrs


class AccountDeleteSerializer(serializers.Serializer):
    password = serializers.CharField(write_only=True)

    def validate_password(self, value):
        if not self.context["request"].user.check_password(value):
            raise serializers.ValidationError("Password is incorrect.")
        return value


class SecurityEventSerializer(serializers.Serializer):
    id = serializers.UUIDField()
    event_type = serializers.CharField()
    ip_address = serializers.IPAddressField(allow_null=True)
    user_agent = serializers.CharField()
    created_at = serializers.DateTimeField()
