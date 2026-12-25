import uuid

from django.conf import settings
from django.contrib.auth.models import AbstractUser, UserManager
from django.core.validators import MaxValueValidator, MinValueValidator, RegexValidator
from django.db import models
from django.db.models.functions import Lower
from django.utils import timezone

from common.models import TimeStampedModel

username_validator = RegexValidator(
    regex=r"^(?!.*\.\.)(?!\.)(?!.*\.$)[a-z0-9._]{3,30}$",
    message="Usernames are 3–30 characters: lowercase letters, numbers, '.' and '_'. "
    "They cannot start/end with '.' or contain '..'.",
)


def avatar_upload_to(instance, filename):
    ext = filename.rsplit(".", 1)[-1].lower() if "." in filename else "jpg"
    return f"avatars/{instance.id}/{uuid.uuid4().hex}.{ext}"


class VyraUserManager(UserManager):
    def get_by_natural_key(self, username):
        return self.get(username__iexact=username)

    def _create_user(self, username, email, password, **extra_fields):
        username = (username or "").strip().lower()
        email = self.normalize_email(email).lower() if email else email
        return super()._create_user(username, email, password, **extra_fields)


class User(AbstractUser):
    """
    The single source of truth for identity: Django JWT auth (no Firebase Auth).
    Public profile fields live on the user to keep feed/profile queries cheap.
    """

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    username = models.CharField(max_length=30, unique=True, validators=[username_validator])
    email = models.EmailField(unique=True)
    display_name = models.CharField(max_length=50, blank=True)
    bio = models.CharField(max_length=150, blank=True)
    website = models.URLField(max_length=200, blank=True)
    # Location is optional, user-entered, coarse text only (e.g. "Nairobi").
    location = models.CharField(max_length=80, blank=True)
    avatar = models.ImageField(upload_to=avatar_upload_to, blank=True)
    is_private = models.BooleanField(default=False)
    # Collected at sign-up for age rules only (apps/accounts/age.py); never shown to others.
    birth_date = models.DateField(null=True, blank=True)
    # Verification badges are granted by staff only, never by the user.
    is_verified = models.BooleanField(default=False)
    email_verified = models.BooleanField(default=False)
    # Embedded in every JWT as the "sv" claim. Incrementing it (logout-all,
    # password change/reset, deletion) instantly invalidates all issued tokens.
    session_version = models.PositiveIntegerField(default=0)

    objects = VyraUserManager()

    REQUIRED_FIELDS = ["email"]

    class Meta:
        constraints = [
            models.UniqueConstraint(Lower("username"), name="user_username_ci_unique"),
            models.UniqueConstraint(Lower("email"), name="user_email_ci_unique"),
        ]

    def save(self, *args, **kwargs):
        self.username = (self.username or "").lower()
        if self.email:
            self.email = self.email.lower()
        super().save(*args, **kwargs)

    def __str__(self):
        return self.username


class UserSettings(models.Model):
    """Per-user preferences synced to the app (theme, language, notifications, AI)."""

    class Theme(models.TextChoices):
        DARK = "dark", "Dark"
        LIGHT = "light", "Light"
        SYSTEM = "system", "System"

    class FeedOrder(models.TextChoices):
        RANKED = "ranked", "Recommended order"
        LATEST = "latest", "Newest first"

    class Audience(models.TextChoices):
        EVERYONE = "everyone", "Everyone"
        FOLLOWING = "following", "People you follow"
        NOBODY = "nobody", "No one"

    user = models.OneToOneField(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="settings")
    theme = models.CharField(max_length=10, choices=Theme.choices, default=Theme.DARK)
    # App UI language and content-translation target are separate on purpose.
    app_language = models.CharField(max_length=10, choices=settings.LANGUAGES, default="en")
    translation_target_language = models.CharField(max_length=10, choices=settings.LANGUAGES, default="en")
    auto_translate = models.BooleanField(default=False)
    interests = models.JSONField(default=list, blank=True)
    onboarding_completed = models.BooleanField(default=False)
    # Personalization is opt-in; private messages are never used for it.
    personalization_enabled = models.BooleanField(default=False)
    # Home order: ranked (relevance + recency + diversity) or latest (newest first).
    home_feed_order = models.CharField(max_length=10, choices=FeedOrder.choices, default=FeedOrder.RANKED)
    # Activity before this moment is ignored by recommendations ("Reset recommendations").
    recommendations_reset_at = models.DateTimeField(null=True, blank=True)
    notify_likes = models.BooleanField(default=True)
    notify_comments = models.BooleanField(default=True)
    notify_follows = models.BooleanField(default=True)
    notify_mentions = models.BooleanField(default=True)
    notify_messages = models.BooleanField(default=True)
    notify_communities = models.BooleanField(default=True)  # join requests and approvals, comments on your posts
    notify_live = models.BooleanField(default=True)  # people you follow going live
    notify_opportunities = models.BooleanField(default=True)  # interest in your listings
    notify_missions = models.BooleanField(default=True)  # mission completed
    # Who may @mention you or tag you in posts. "following" = accounts you follow.
    allow_mentions_from = models.CharField(max_length=10, choices=Audience.choices, default=Audience.EVERYONE)
    allow_tags_from = models.CharField(max_length=10, choices=Audience.choices, default=Audience.EVERYONE)
    review_tags = models.BooleanField(default=False)  # on -> tags wait for your approval before showing
    # Off (default): stories are deleted 15 minutes after they expire unless they're in a highlight.
    # On: expired stories are kept in your private archive so you can add them to highlights later.
    archive_stories = models.BooleanField(default=False)
    # Time management. The app enforces these on the device; null means off.
    daily_limit_minutes = models.PositiveSmallIntegerField(
        null=True, blank=True, validators=[MinValueValidator(5), MaxValueValidator(1440)]
    )
    break_reminder_minutes = models.PositiveSmallIntegerField(
        null=True, blank=True, validators=[MinValueValidator(5), MaxValueValidator(180)]
    )
    # Off -> others don't see when you've read their messages (and you don't see theirs).
    read_receipts_enabled = models.BooleanField(default=True)
    # Who may message you directly: everyone (others' messages land in requests) or nobody new.
    allow_message_requests = models.BooleanField(default=True)
    # AURI consent controls. Personalization (interests) is gated by personalization_enabled above.
    auri_enabled = models.BooleanField(default=True)
    auri_save_history = models.BooleanField(default=True)  # off -> AURI conversations aren't kept
    updated_at = models.DateTimeField(auto_now=True)

    def __str__(self):
        return f"Settings({self.user_id})"


class EmailChange(models.Model):
    """A new address waiting for its link to be opened. The link carries the id, so deleting the row ends it."""

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    user = models.OneToOneField(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="email_change")
    email = models.EmailField()
    requested_at = models.DateTimeField(default=timezone.now, db_index=True)

    def __str__(self):
        return f"EmailChange({self.user_id})"


class LoginSession(TimeStampedModel):
    """
    One signed-in device: created at sign-in, carried in every token as the `sid` claim and
    kept across refreshes. Listing these is "Where you're signed in"; revoking one signs that
    device out (refresh fails at once, its access token within a minute or two).
    """

    class Platform(models.TextChoices):
        ANDROID = "android", "Android"
        IOS = "ios", "iOS"
        WEB = "web", "Web"
        OTHER = "other", "Other"

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="login_sessions")
    device_name = models.CharField(max_length=60, blank=True)  # from the X-Device-Name header, e.g. "Pixel 8"
    platform = models.CharField(max_length=10, choices=Platform.choices, default=Platform.OTHER)
    app_version = models.CharField(max_length=40, blank=True)
    user_agent = models.CharField(max_length=255, blank=True)
    ip_address = models.GenericIPAddressField(null=True, blank=True)  # last seen; shown only to the owner
    last_seen_at = models.DateTimeField()
    revoked_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        indexes = [models.Index(fields=["user", "revoked_at", "-last_seen_at"])]


class SecurityEvent(TimeStampedModel):
    """Audit log of security-relevant account events. Never stores secrets."""

    class Type(models.TextChoices):
        REGISTER = "register", "Registered"
        LOGIN = "login", "Logged in"
        LOGIN_FAILED = "login_failed", "Failed login"
        LOGOUT = "logout", "Logged out"
        LOGOUT_ALL = "logout_all", "Logged out of all devices"
        PASSWORD_CHANGED = "password_changed", "Password changed"
        PASSWORD_RESET_REQUESTED = "password_reset_requested", "Password reset requested"
        PASSWORD_RESET = "password_reset", "Password reset"
        PRIVACY_CHANGED = "privacy_changed", "Account privacy changed"
        DATA_EXPORT_REQUESTED = "data_export_requested", "Data export requested"
        SESSION_REVOKED = "session_revoked", "Signed out a device"
        EMAIL_VERIFIED = "email_verified", "Email verified"
        EMAIL_CHANGE_REQUESTED = "email_change_requested", "Email change requested"
        EMAIL_CHANGED = "email_changed", "Email changed"
        TWO_FACTOR_ENABLED = "two_factor_enabled", "Two-factor authentication turned on"
        TWO_FACTOR_DISABLED = "two_factor_disabled", "Two-factor authentication turned off"
        TWO_FACTOR_FAILED = "two_factor_failed", "Wrong two-factor code"
        TWO_FACTOR_RECOVERY_USED = "two_factor_recovery_used", "Recovery code used"
        SOCIAL_LINKED = "social_linked", "Google or Apple account linked"
        SOCIAL_UNLINKED = "social_unlinked", "Google or Apple account unlinked"

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="security_events")
    event_type = models.CharField(max_length=40, choices=Type.choices)
    device_name = models.CharField(max_length=60, blank=True)  # as in LoginSession; what the device says, not proof
    platform = models.CharField(max_length=10, choices=LoginSession.Platform.choices, blank=True)
    ip_address = models.GenericIPAddressField(null=True, blank=True)
    user_agent = models.CharField(max_length=255, blank=True)

    class Meta:
        indexes = [models.Index(fields=["user", "-created_at"])]
