from rest_framework import serializers


class TwoFactorStatusSerializer(serializers.Serializer):
    enabled = serializers.BooleanField()
    required = serializers.BooleanField(help_text="Staff and moderators must use two-factor authentication")
    confirmed_at = serializers.DateTimeField(allow_null=True)
    recovery_codes_left = serializers.IntegerField()


class PasswordSerializer(serializers.Serializer):
    password = serializers.CharField(write_only=True, style={"input_type": "password"})


class SetupSerializer(serializers.Serializer):
    secret = serializers.CharField(help_text="Base32 key for typing into an authenticator app")
    otpauth_uri = serializers.CharField(help_text="otpauth:// link; show it as a QR code")


class CodeSerializer(serializers.Serializer):
    code = serializers.CharField(max_length=20, help_text="6-digit code, or a recovery code where allowed")


class DisableSerializer(PasswordSerializer, CodeSerializer):
    pass


class RecoveryCodesSerializer(serializers.Serializer):
    recovery_codes = serializers.ListField(child=serializers.CharField(), help_text="Shown once; each works once")


class ConfirmResponseSerializer(RecoveryCodesSerializer):
    access = serializers.CharField(help_text="New tokens for this device, marked as two-factor")
    refresh = serializers.CharField()


class VerifySerializer(CodeSerializer):
    challenge = serializers.CharField(max_length=1000)
