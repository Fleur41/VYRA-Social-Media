from rest_framework import serializers

from apps.accounts.age import validate_birth_date
from apps.accounts.models import username_validator

from .models import SocialIdentity


class SocialSignInSerializer(serializers.Serializer):
    id_token = serializers.CharField(max_length=8000, help_text="The ID token from the Google or Apple SDK")
    nonce = serializers.CharField(
        max_length=200, required=False, help_text="The raw nonce the app passed to the SDK (recommended)"
    )
    # Only for a first sign-in that creates an account (otherwise ignored):
    username = serializers.CharField(max_length=30, required=False)
    birth_date = serializers.DateField(required=False, help_text="Used only for age rules; never shown to others.")
    display_name = serializers.CharField(max_length=50, required=False, allow_blank=True, default="")
    accept_terms = serializers.BooleanField(required=False, default=False)

    def validate_username(self, value):
        from django.contrib.auth import get_user_model

        value = value.strip().lower()
        username_validator(value)
        if get_user_model().objects.filter(username__iexact=value).exists():
            raise serializers.ValidationError("This username is taken.")
        return value

    def validate_birth_date(self, value):
        try:
            validate_birth_date(value)
        except ValueError as exc:
            raise serializers.ValidationError(str(exc)) from None
        return value


class SocialLinkSerializer(serializers.Serializer):
    id_token = serializers.CharField(max_length=8000)
    nonce = serializers.CharField(max_length=200, required=False)


class SocialIdentitySerializer(serializers.ModelSerializer):
    class Meta:
        model = SocialIdentity
        fields = ("provider", "email", "created_at", "last_used_at")
        read_only_fields = fields


class SocialProvidersSerializer(serializers.Serializer):
    google = serializers.BooleanField()
    apple = serializers.BooleanField()
