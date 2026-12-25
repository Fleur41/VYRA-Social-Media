"""
Base settings shared by every environment.

All secrets and environment-specific values come from environment variables
(see `.env.example`). Nothing secret is hardcoded here.
"""

from datetime import timedelta
from pathlib import Path

import environ
from celery.schedules import crontab

BASE_DIR = Path(__file__).resolve().parent.parent.parent

env = environ.Env()
# A local .env file is optional; real deployments inject env vars directly.
# DJANGO_READ_DOT_ENV=false skips it (the production settings test uses this).
if env.bool("DJANGO_READ_DOT_ENV", default=True):
    environ.Env.read_env(BASE_DIR / ".env", overwrite=False)

SECRET_KEY = env("DJANGO_SECRET_KEY")
DEBUG = env.bool("DJANGO_DEBUG", default=False)
ALLOWED_HOSTS = env.list("DJANGO_ALLOWED_HOSTS", default=[])

# ---------------------------------------------------------------------------
# Applications
# ---------------------------------------------------------------------------
DJANGO_APPS = [
    "django.contrib.admin",
    "django.contrib.auth",
    "django.contrib.contenttypes",
    "django.contrib.sessions",
    "django.contrib.messages",
    "django.contrib.staticfiles",
    "django.contrib.postgres",  # trigram search lookups (apps/search); harmless on SQLite
]

THIRD_PARTY_APPS = [
    "channels",
    "rest_framework",
    "rest_framework_simplejwt.token_blacklist",
    "django_filters",
    "drf_spectacular",
    "corsheaders",
]

# Each VYRA API resource lives in its own app under `apps/`.
LOCAL_APPS = [
    "common",
    "apps.accounts",
    "apps.social_graph",
    "apps.posts",
    "apps.interactions",
    "apps.notifications",
    "apps.moderation",
    "apps.reels",
    "apps.stories",
    "apps.translation",
    "apps.downloads",
    "apps.visual_search",
    "apps.realtime",
    "apps.messaging",
    "apps.calls",
    "apps.missions",
    "apps.auri",
    "apps.communities",
    "apps.opportunities",
    "apps.live",
    "apps.data_export",
    "apps.search",
    "apps.tagging",
    "apps.recommendations",
    "apps.highlights",
    "apps.insights",
    "apps.activity",
    "apps.legal",
    "apps.support",
    "apps.twofactor",
    "apps.social_login",
    "apps.antispam",
    "apps.analytics",
]

INSTALLED_APPS = DJANGO_APPS + THIRD_PARTY_APPS + LOCAL_APPS

MIDDLEWARE = [
    "django.middleware.security.SecurityMiddleware",
    "whitenoise.middleware.WhiteNoiseMiddleware",  # admin static files without a separate server
    "corsheaders.middleware.CorsMiddleware",
    "django.contrib.sessions.middleware.SessionMiddleware",
    "django.middleware.common.CommonMiddleware",
    "django.middleware.csrf.CsrfViewMiddleware",
    "django.contrib.auth.middleware.AuthenticationMiddleware",
    "django.contrib.messages.middleware.MessageMiddleware",
    "apps.twofactor.middleware.AdminGuardMiddleware",  # admin: network allowlist + staff 2FA
    "apps.antispam.checks.AntispamMiddleware",  # records writes stopped by spam checks after rollback
    "django.middleware.clickjacking.XFrameOptionsMiddleware",
    # Sends a policy only for views that set one (the web account-deletion page); SECURE_CSP stays empty.
    "django.middleware.csp.ContentSecurityPolicyMiddleware",
    "common.middleware.RequestIDMiddleware",
    "common.observability.MetricsMiddleware",
]

ROOT_URLCONF = "config.urls"
WSGI_APPLICATION = "config.wsgi.application"
ASGI_APPLICATION = "config.asgi.application"

TEMPLATES = [
    {
        "BACKEND": "django.template.backends.django.DjangoTemplates",
        "DIRS": [],
        "APP_DIRS": True,
        "OPTIONS": {
            "context_processors": [
                "django.template.context_processors.request",
                "django.contrib.auth.context_processors.auth",
                "django.contrib.messages.context_processors.messages",
                "django.template.context_processors.csp",
            ],
        },
    },
]

# ---------------------------------------------------------------------------
# Database — PostgreSQL is the primary database.
# ---------------------------------------------------------------------------
DATABASES = {"default": env.db("DATABASE_URL")}
DATABASES["default"]["ATOMIC_REQUESTS"] = True
DATABASES["default"]["CONN_MAX_AGE"] = env.int("DB_CONN_MAX_AGE", default=60)

DEFAULT_AUTO_FIELD = "django.db.models.BigAutoField"
AUTH_USER_MODEL = "accounts.User"

# ---------------------------------------------------------------------------
# Auth / passwords
# ---------------------------------------------------------------------------
AUTH_PASSWORD_VALIDATORS = [
    {"NAME": "django.contrib.auth.password_validation.UserAttributeSimilarityValidator"},
    {"NAME": "django.contrib.auth.password_validation.MinimumLengthValidator", "OPTIONS": {"min_length": 8}},
    {"NAME": "django.contrib.auth.password_validation.CommonPasswordValidator"},
    {"NAME": "django.contrib.auth.password_validation.NumericPasswordValidator"},
]

# ---------------------------------------------------------------------------
# Internationalisation
# ---------------------------------------------------------------------------
LANGUAGE_CODE = "en"
LANGUAGES = [
    ("en", "English"),
    ("sw", "Kiswahili"),
    ("fr", "Français"),
    ("es", "Español"),
    ("ar", "العربية"),
    ("hi", "हिन्दी"),
    ("pt", "Português"),
    ("zh-hans", "中文"),
]
TIME_ZONE = "UTC"
USE_I18N = True
USE_TZ = True

# ---------------------------------------------------------------------------
# Static & media storage
# ---------------------------------------------------------------------------
STATIC_URL = "static/"
STATIC_ROOT = BASE_DIR / "staticfiles"
MEDIA_URL = "media/"
MEDIA_ROOT = BASE_DIR / "media"

USE_S3 = env.bool("USE_S3", default=False)
if USE_S3:
    # Private bucket + signed, expiring URLs for all user media.
    STORAGES = {
        "default": {
            "BACKEND": "common.storage.MediaStorage",
            "OPTIONS": {
                "bucket_name": env("AWS_STORAGE_BUCKET_NAME"),
                "region_name": env("AWS_S3_REGION_NAME", default=None),
                "endpoint_url": env("AWS_S3_ENDPOINT_URL", default=None),
                # Links for phones and browsers, when they reach the storage at another address.
                "public_endpoint_url": env("AWS_S3_PUBLIC_ENDPOINT_URL", default=None),
                "custom_domain": env("AWS_S3_CUSTOM_DOMAIN", default=None),
                "default_acl": "private",
                "querystring_auth": True,
                "querystring_expire": env.int("MEDIA_URL_EXPIRE_SECONDS", default=3600),
                "file_overwrite": False,
            },
        },
        "staticfiles": {"BACKEND": "django.contrib.staticfiles.storage.StaticFilesStorage"},
    }
else:
    STORAGES = {
        "default": {"BACKEND": "django.core.files.storage.FileSystemStorage"},
        "staticfiles": {"BACKEND": "django.contrib.staticfiles.storage.StaticFilesStorage"},
    }

# Upload limits (validated per file in common.validators)
MAX_IMAGE_UPLOAD_BYTES = env.int("MAX_IMAGE_UPLOAD_BYTES", default=10 * 1024 * 1024)
MAX_VIDEO_UPLOAD_BYTES = env.int("MAX_VIDEO_UPLOAD_BYTES", default=200 * 1024 * 1024)
MAX_MEDIA_PER_POST = 10
MAX_VIDEO_SECONDS = env.int("MAX_VIDEO_SECONDS", default=600)
# Transcoding (posts, reels, stories, message videos): H.264 MP4 without metadata. The shorter side of
# the main file is capped at the first value; smaller versions are made for the others.
VIDEO_RENDITIONS = [int(v) for v in env.list("VIDEO_RENDITIONS", default=["1080", "720", "480"])]
VIDEO_CRF = env.int("VIDEO_CRF", default=23)  # lower = better quality, bigger files
VIDEO_PRESET = env("VIDEO_PRESET", default="veryfast")  # slower presets = smaller files, more CPU
VIDEO_TRANSCODE_TIMEOUT_SECONDS = env.int("VIDEO_TRANSCODE_TIMEOUT_SECONDS", default=900)
MAX_STORY_VIDEO_SECONDS = env.int("MAX_STORY_VIDEO_SECONDS", default=60)
MAX_REEL_SECONDS = env.int("MAX_REEL_SECONDS", default=180)
DATA_UPLOAD_MAX_MEMORY_SIZE = 5 * 1024 * 1024

# ---------------------------------------------------------------------------
# Django REST Framework
# ---------------------------------------------------------------------------
# Proxies in front of the app that append to X-Forwarded-For (a load balancer = 1). 0 ignores the
# header, which anyone can forge. Used for audit IPs, rate limits and the admin network allowlist.
TRUSTED_PROXY_COUNT = env.int("TRUSTED_PROXY_COUNT", default=0)

# Staff and moderators must pass two-factor authentication for the admin and staff API endpoints.
STAFF_REQUIRE_2FA = env.bool("STAFF_REQUIRE_2FA", default=True)
TWO_FACTOR_ISSUER = env("TWO_FACTOR_ISSUER", default="VYRA")
# Encrypts authenticator secrets; falls back to SECRET_KEY (then rotating SECRET_KEY resets everyone's 2FA).
TWO_FACTOR_ENCRYPTION_KEY = env("TWO_FACTOR_ENCRYPTION_KEY", default="")
TWO_FACTOR_MAX_ATTEMPTS = env.int("TWO_FACTOR_MAX_ATTEMPTS", default=5)  # wrong codes per 15 minutes
TWO_FACTOR_CHALLENGE_SECONDS = env.int("TWO_FACTOR_CHALLENGE_SECONDS", default=300)

# Sign in with Google / Apple (apps/social_login, ADR-043). Each is off until its client ids are
# set: the OAuth client ids (Google) or the app's bundle/service ids (Apple) that tokens are issued for.
GOOGLE_OAUTH_CLIENT_IDS = env.list("GOOGLE_OAUTH_CLIENT_IDS", default=[])
APPLE_CLIENT_IDS = env.list("APPLE_CLIENT_IDS", default=[])
# The admin's path, and the networks allowed to reach it (CIDRs; empty = anywhere).
ADMIN_URL = env("ADMIN_URL", default="admin/").strip("/") + "/"
ADMIN_ALLOWED_NETWORKS = env.list("ADMIN_ALLOWED_NETWORKS", default=[])

REST_FRAMEWORK = {
    "NUM_PROXIES": TRUSTED_PROXY_COUNT,  # throttles identify clients the same way as common/net.py
    "DEFAULT_AUTHENTICATION_CLASSES": [
        "apps.accounts.authentication.VyraJWTAuthentication",
    ],
    "DEFAULT_PERMISSION_CLASSES": ["rest_framework.permissions.IsAuthenticated"],
    "DEFAULT_RENDERER_CLASSES": ["rest_framework.renderers.JSONRenderer"],
    "DEFAULT_PAGINATION_CLASS": "common.pagination.DefaultCursorPagination",
    "PAGE_SIZE": 20,
    "DEFAULT_FILTER_BACKENDS": ["django_filters.rest_framework.DjangoFilterBackend"],
    "DEFAULT_SCHEMA_CLASS": "drf_spectacular.openapi.AutoSchema",
    "EXCEPTION_HANDLER": "common.exceptions.vyra_exception_handler",
    "DEFAULT_THROTTLE_CLASSES": [
        "rest_framework.throttling.AnonRateThrottle",
        "rest_framework.throttling.UserRateThrottle",
        "rest_framework.throttling.ScopedRateThrottle",
    ],
    "DEFAULT_THROTTLE_RATES": {
        "anon": env("THROTTLE_ANON", default="60/min"),
        "user": env("THROTTLE_USER", default="600/min"),
        "auth_login": env("THROTTLE_LOGIN", default="10/min"),
        "auth_register": env("THROTTLE_REGISTER", default="5/min"),
        "password_reset": env("THROTTLE_PASSWORD_RESET", default="5/hour"),
        "uploads": env("THROTTLE_UPLOADS", default="30/hour"),
        "comments": env("THROTTLE_COMMENTS", default="60/min"),
        "follows": env("THROTTLE_FOLLOWS", default="60/min"),
        "reports": env("THROTTLE_REPORTS", default="20/hour"),
        "translation": env("THROTTLE_TRANSLATION", default="60/hour"),
        "downloads": env("THROTTLE_DOWNLOADS", default="30/hour"),
        "visual_search": env("THROTTLE_VISUAL_SEARCH", default="30/hour"),
        "messages": env("THROTTLE_MESSAGES", default="120/min"),
        "calls": env("THROTTLE_CALLS", default="30/hour"),
        "auri": env("THROTTLE_AURI", default="20/min"),
        "communities": env("THROTTLE_COMMUNITIES", default="10/day"),
        "community_posts": env("THROTTLE_COMMUNITY_POSTS", default="30/hour"),
        "opportunities": env("THROTTLE_OPPORTUNITIES", default="10/day"),
        "opportunity_responses": env("THROTTLE_OPPORTUNITY_RESPONSES", default="30/hour"),
        "lives": env("THROTTLE_LIVES", default="20/day"),
        "live_comments": env("THROTTLE_LIVE_COMMENTS", default="30/min"),
        "search": env("THROTTLE_SEARCH", default="120/min"),
        "email_verify": env("THROTTLE_EMAIL_VERIFY", default="5/hour"),
        "email_change": env("THROTTLE_EMAIL_CHANGE", default="10/hour"),
        "support": env("THROTTLE_SUPPORT", default="10/hour"),
        "views": env("THROTTLE_VIEWS", default="240/min"),
        "shares": env("THROTTLE_SHARES", default="60/min"),
    },
    "TEST_REQUEST_DEFAULT_FORMAT": "json",
}

SIMPLE_JWT = {
    "ACCESS_TOKEN_LIFETIME": timedelta(minutes=env.int("JWT_ACCESS_MINUTES", default=15)),
    "REFRESH_TOKEN_LIFETIME": timedelta(days=env.int("JWT_REFRESH_DAYS", default=30)),
    # Every refresh returns a new refresh token and revokes the old one.
    "ROTATE_REFRESH_TOKENS": True,
    "BLACKLIST_AFTER_ROTATION": True,
    "UPDATE_LAST_LOGIN": True,
    "AUTH_HEADER_TYPES": ("Bearer",),
    "USER_ID_FIELD": "id",
    "USER_ID_CLAIM": "user_id",
    "SIGNING_KEY": env("JWT_SIGNING_KEY", default=SECRET_KEY),
}

SPECTACULAR_SETTINGS = {
    "TITLE": "VYRA API",
    "DESCRIPTION": "Your world. Your people. Your vibe. — VYRA backend API.",
    "VERSION": "1.0.0",
    "SERVE_INCLUDE_SCHEMA": False,
    "COMPONENT_SPLIT_REQUEST": True,
    "SCHEMA_PATH_PREFIX": r"/api/v1",
    "ENUM_NAME_OVERRIDES": {
        "LanguageEnum": "config.settings.base.LANGUAGES",
        "LanguageCodeEnum": "apps.translation.serializers.LANGUAGE_CODES",
        "ReportTargetTypeEnum": "apps.moderation.models.Report.TargetType",
        "TranslationSourceTypeEnum": "apps.translation.models.Translation.SourceType",
        "PostKindEnum": "apps.posts.models.Post.Kind",
        "FollowStatusEnum": "apps.social_graph.selectors.FOLLOW_STATES",
        "FeedOrderEnum": "apps.accounts.models.UserSettings.FeedOrder",
        "ProblemCategoryEnum": "apps.support.models.ProblemReport.Category",
        "CategoryEnum": "apps.missions.models.MissionTemplate.Category",
        "AudienceEnum": "apps.accounts.models.UserSettings.Audience",
        "PostTagStatusEnum": "apps.tagging.models.PostTag.Status",
        "ConversationKindEnum": "apps.messaging.models.Conversation.Kind",
        "MessageKindEnum": "apps.messaging.models.Message.Kind",
        "AttachmentKindEnum": "apps.messaging.models.Attachment.Kind",
        "AttachmentUploadKindEnum": "apps.messaging.serializers.UPLOAD_KINDS",
        "CallKindEnum": "apps.calls.models.CallSession.Kind",
        "CallStatusEnum": "apps.calls.models.CallSession.Status",
        "AuriMessageStatusEnum": "apps.auri.models.AuriMessage.Status",
        "AuriActionStatusEnum": "apps.auri.models.AuriAction.Status",
        "AuriActionKindEnum": "apps.auri.models.AuriAction.Kind",
        "AuriFeedbackEnum": "apps.auri.models.AuriMessage.Feedback",
        "TranslationRatingEnum": "apps.translation.models.TranslationFeedback.Rating",
        "MissionStepKindEnum": "apps.missions.models.MissionStep.Kind",
        "MissionEnrollmentStatusEnum": "apps.missions.models.MissionEnrollment.Status",
        "PostVisibilityEnum": "apps.posts.models.Post.Visibility",
        "CommunityVisibilityEnum": "apps.communities.models.Community.Visibility",
        "CommunityRoleEnum": "apps.communities.models.Membership.Role",
        "CommunityAssignableRoleEnum": "apps.communities.serializers.ASSIGNABLE_ROLES",
        "CommunityMembershipStatusEnum": "apps.communities.models.Membership.Status",
        "CommunityModActionEnum": "apps.communities.models.ModLogEntry.Action",
        "OpportunityKindEnum": "apps.opportunities.models.Opportunity.Kind",
        "OpportunityLocationTypeEnum": "apps.opportunities.models.Opportunity.LocationType",
        "OpportunityStatusEnum": "apps.opportunities.models.Opportunity.Status",
        "OpportunityResponseStatusEnum": "apps.opportunities.models.OpportunityResponse.Status",
        "LiveAudienceEnum": "apps.live.models.LiveSession.Audience",
        "StoryAudienceEnum": "apps.stories.models.Story.Audience",
        "LiveStatusEnum": "apps.live.models.LiveSession.Status",
        "LiveEndReasonEnum": "apps.live.models.LiveSession.EndReason",
        "ReportReasonEnum": "apps.moderation.models.Report.Reason",
        "ReportStatusEnum": "apps.moderation.models.Report.Status",
        "ModerationActionKindEnum": "apps.moderation.models.ModerationAction.Kind",
        "ModerationDecisionEnum": "apps.moderation.services.DECISIONS",
        "AppealStatusEnum": "apps.moderation.models.Appeal.Status",
        "AppealDecisionEnum": "apps.moderation.serializers.APPEAL_DECISIONS",
    },
}

# ---------------------------------------------------------------------------
# CORS (the Android app does not need CORS; this is for web tooling)
# ---------------------------------------------------------------------------
CORS_ALLOWED_ORIGINS = env.list("CORS_ALLOWED_ORIGINS", default=[])

# ---------------------------------------------------------------------------
# Celery / Redis
# ---------------------------------------------------------------------------
REDIS_URL = env("REDIS_URL", default="redis://localhost:6379/0")
CELERY_BROKER_URL = env("CELERY_BROKER_URL", default=REDIS_URL)
CELERY_RESULT_BACKEND = env("CELERY_RESULT_BACKEND", default=REDIS_URL)
CELERY_TASK_ALWAYS_EAGER = env.bool("CELERY_TASK_ALWAYS_EAGER", default=False)
CELERY_TASK_ACKS_LATE = True
CELERY_TASK_TIME_LIMIT = 300
CELERY_BEAT_SCHEDULE = {
    "flush-expired-tokens-daily": {
        "task": "apps.accounts.tasks.flush_expired_tokens",
        "schedule": 60 * 60 * 24,
    },
    "purge-closed-problem-reports": {
        "task": "apps.support.tasks.purge_closed_problem_reports",
        "schedule": crontab(hour=4, minute=10),
    },
    "purge-old-sessions": {
        "task": "apps.accounts.tasks.purge_old_sessions",
        "schedule": crontab(hour=4, minute=0),
    },
    "purge-expired-email-changes": {
        "task": "apps.accounts.tasks.purge_expired_email_changes",
        "schedule": crontab(hour=4, minute=5),
    },
    "purge-daily-usage": {
        "task": "apps.activity.tasks.purge_daily_usage",
        "schedule": crontab(hour=3, minute=50),
    },
    "purge-post-views": {
        "task": "apps.insights.tasks.purge_post_views",
        "schedule": crontab(hour=3, minute=40),
    },
    "purge-expired-stories": {
        "task": "apps.stories.tasks.purge_expired_stories",
        "schedule": 60 * 15,
    },
    "expire-unanswered-calls": {
        "task": "apps.calls.tasks.expire_unanswered_calls",
        "schedule": 15,
    },
    "expire-auri-actions": {
        "task": "apps.auri.tasks.expire_auri_actions",
        "schedule": 60 * 10,
    },
    "purge-unsaved-auri-history": {
        "task": "apps.auri.tasks.purge_unsaved_auri_history",
        "schedule": 60 * 60,
    },
    "send-opportunity-reminders": {
        "task": "apps.opportunities.tasks.send_opportunity_reminders",
        "schedule": crontab(minute=30),
    },
    "send-live-reminders": {
        "task": "apps.live.tasks.send_live_reminders",
        "schedule": 60,
    },
    "end-stale-lives": {
        "task": "apps.live.tasks.end_stale_lives",
        "schedule": 60 * 5,
    },
    "purge-live-chat": {
        "task": "apps.live.tasks.purge_live_chat",
        "schedule": crontab(minute=15, hour=3),
    },
    "lift-expired-suspensions": {
        "task": "apps.moderation.tasks.lift_expired_suspensions",
        "schedule": 60 * 10,
    },
    "purge-report-snapshots": {
        "task": "apps.moderation.tasks.purge_report_snapshots",
        "schedule": crontab(minute=45, hour=3),
    },
    "expire-data-exports": {
        "task": "apps.data_export.tasks.expire_data_exports",
        "schedule": crontab(minute=0, hour=4),
    },
    "send-mission-reminders": {
        "task": "apps.missions.tasks.send_mission_reminders",
        "schedule": crontab(minute=0),
    },
    "cleanup-orphan-media-hourly": {
        "task": "apps.posts.tasks.cleanup_orphan_media",
        "schedule": 60 * 60,
    },
    "purge-spam-signals": {
        "task": "apps.antispam.tasks.purge_spam_signals",
        "schedule": crontab(minute=15, hour=4),
    },
    "analytics-flush-counters": {
        "task": "apps.analytics.tasks.flush_counters",
        "schedule": 5 * 60,
    },
    "analytics-rollup-yesterday": {
        "task": "apps.analytics.tasks.rollup_yesterday",
        "schedule": crontab(minute=20, hour=0),  # UTC: yesterday is complete
    },
}

CACHES = {
    "default": {
        "BACKEND": "django.core.cache.backends.redis.RedisCache",
        "LOCATION": REDIS_URL,
    }
}

# ---------------------------------------------------------------------------
# Email (password reset, verification)
# ---------------------------------------------------------------------------
# Django 6.1+ MAILERS configuration (replaces the deprecated EMAIL_* settings).
EMAIL_BACKEND_PATH = env("EMAIL_BACKEND", default="django.core.mail.backends.smtp.EmailBackend")


def build_mailers(backend_path):
    options = {}
    if backend_path.endswith("smtp.EmailBackend"):
        options = {
            "host": env("EMAIL_HOST", default="localhost"),
            "port": env.int("EMAIL_PORT", default=587),
            "username": env("EMAIL_HOST_USER", default=""),
            "password": env("EMAIL_HOST_PASSWORD", default=""),
            "use_tls": env.bool("EMAIL_USE_TLS", default=True),
            "timeout": 10,
        }
    return {"default": {"BACKEND": backend_path, "OPTIONS": options}}


MAILERS = build_mailers(EMAIL_BACKEND_PATH)
DEFAULT_FROM_EMAIL = env("DEFAULT_FROM_EMAIL", default="VYRA <no-reply@vyra.local>")
PASSWORD_RESET_TIMEOUT = 60 * 60  # 1 hour

# ---------------------------------------------------------------------------
# Logging — structured key/value logs, never tokens or passwords.
# ---------------------------------------------------------------------------
LOGGING = {
    "version": 1,
    "disable_existing_loggers": False,
    "filters": {"request_id": {"()": "common.middleware.RequestIDLogFilter"}},
    "formatters": {
        "kv": {
            "format": "ts=%(asctime)s level=%(levelname)s logger=%(name)s request_id=%(request_id)s msg=%(message)s",
        },
        "json": {"()": "common.logging.JsonFormatter"},
    },
    "handlers": {
        "console": {
            "class": "logging.StreamHandler",
            "formatter": env("LOG_FORMAT", default="kv"),  # kv | json
            "filters": ["request_id"],
        },
    },
    "root": {"handlers": ["console"], "level": env("LOG_LEVEL", default="INFO")},
    "loggers": {
        "django.db.backends": {"level": "WARNING"},
    },
}

# Deep link / web URL the reset email points to; the app reads ?uid=&token=.
PASSWORD_RESET_URL = env("PASSWORD_RESET_URL", default="vyra://auth/reset-password")
# Where the email confirmation link points; the app (or the web page at /account/verify-email/) reads ?token=.
EMAIL_VERIFY_URL = env("EMAIL_VERIFY_URL", default="vyra://auth/verify-email")
EMAIL_VERIFY_DAYS = env.int("EMAIL_VERIFY_DAYS", default=3)
SESSION_RETENTION_DAYS = env.int("SESSION_RETENTION_DAYS", default=30)  # signed-out/unused sessions are forgotten

# ---------------------------------------------------------------------------
# Translation provider (see apps/translation/providers/__init__.py)
# ---------------------------------------------------------------------------
TRANSLATION_PROVIDER = env("TRANSLATION_PROVIDER", default="disabled")
LIBRETRANSLATE_URL = env("LIBRETRANSLATE_URL", default="")
LIBRETRANSLATE_API_KEY = env("LIBRETRANSLATE_API_KEY", default="")
GOOGLE_TRANSLATE_API_KEY = env("GOOGLE_TRANSLATE_API_KEY", default="")
# Fake/stub providers are allowed only in dev and tests, never in production.
ALLOW_FAKE_PROVIDERS = False

# Signed download links (local storage). S3 links use MEDIA_URL_EXPIRE_SECONDS.
DOWNLOAD_LINK_TTL_SECONDS = env.int("DOWNLOAD_LINK_TTL_SECONDS", default=300)

# Visual search (perceptual-hash MVP)
VISUAL_SEARCH_MAX_DISTANCE = env.int("VISUAL_SEARCH_MAX_DISTANCE", default=12)  # of 64 bits
VISUAL_SEARCH_CANDIDATES = env.int("VISUAL_SEARCH_CANDIDATES", default=20000)

# ---------------------------------------------------------------------------
# Real-time (Django Channels). Redis channel layer; in-memory only in tests.
# ---------------------------------------------------------------------------
CHANNEL_LAYERS = {
    "default": {
        "BACKEND": "channels_redis.core.RedisChannelLayer",
        "CONFIG": {
            # Sockets wait up to 5 s at a time for the next event. redis-py 8 gives up after 5 s by default,
            # which would end every quiet connection, so it has to be more patient than that.
            "hosts": [{"address": env("CHANNELS_REDIS_URL", default=REDIS_URL), "socket_timeout": 15}],
            "capacity": 1500,
            "expiry": 30,
        },
    }
}

# Messaging
MAX_MESSAGE_FILE_BYTES = env.int("MAX_MESSAGE_FILE_BYTES", default=25 * 1024 * 1024)

# ---------------------------------------------------------------------------
# Push notifications: disabled | fcm   (fake = dev/tests only)
# ---------------------------------------------------------------------------
PUSH_PROVIDER = env("PUSH_PROVIDER", default="disabled")
FCM_PROJECT_ID = env("FCM_PROJECT_ID", default="")
FCM_SERVICE_ACCOUNT_FILE = env("FCM_SERVICE_ACCOUNT_FILE", default="")

# ---------------------------------------------------------------------------
# Calls (WebRTC). Media is peer-to-peer; Django only stores metadata and relays signaling.
# ---------------------------------------------------------------------------
CALL_RING_SECONDS = env.int("CALL_RING_SECONDS", default=45)
CALL_MAX_PARTICIPANTS = env.int("CALL_MAX_PARTICIPANTS", default=8)  # mesh topology limit
STUN_URLS = env.list("STUN_URLS", default=["stun:stun.l.google.com:19302"])
TURN_URLS = env.list("TURN_URLS", default=[])  # e.g. turn:turn.example.com:3478?transport=udp
TURN_SECRET = env("TURN_SECRET", default="")  # coturn static-auth-secret
TURN_CREDENTIAL_TTL_SECONDS = env.int("TURN_CREDENTIAL_TTL_SECONDS", default=60 * 60)

# ---------------------------------------------------------------------------
# AURI: disabled (default) | anthropic   (fake = dev/tests only)
# The API key stays on the server; the app never sees it.
# ---------------------------------------------------------------------------
AURI_PROVIDER = env("AURI_PROVIDER", default="disabled")
ANTHROPIC_API_KEY = env("ANTHROPIC_API_KEY", default="")
AURI_MODEL = env("AURI_MODEL", default="claude-opus-5-5")
AURI_EFFORT = env("AURI_EFFORT", default="medium")  # low | medium | high | xhigh | max
AURI_MAX_OUTPUT_TOKENS = env.int("AURI_MAX_OUTPUT_TOKENS", default=8000)  # per-reply cost cap
AURI_TIMEOUT_SECONDS = env.float("AURI_TIMEOUT_SECONDS", default=90.0)
AURI_REFUSAL_FALLBACK = env.bool("AURI_REFUSAL_FALLBACK", default=True)  # server-side fallback on policy declines
AURI_MAX_TOOL_ROUNDS = env.int("AURI_MAX_TOOL_ROUNDS", default=4)
AURI_HISTORY_MESSAGES = env.int("AURI_HISTORY_MESSAGES", default=20)
AURI_ACTION_TTL_SECONDS = env.int("AURI_ACTION_TTL_SECONDS", default=60 * 60)
AURI_DAILY_REQUESTS = env.int("AURI_DAILY_REQUESTS", default=50)
AURI_DAILY_TOKENS = env.int("AURI_DAILY_TOKENS", default=300_000)
AURI_GLOBAL_DAILY_TOKENS = env.int("AURI_GLOBAL_DAILY_TOKENS", default=0)  # 0 = no global cap

# ---------------------------------------------------------------------------
# Communities
# ---------------------------------------------------------------------------
COMMUNITY_MAX_CREATED_PER_USER = env.int("COMMUNITY_MAX_CREATED_PER_USER", default=10)

# Opportunities: opt-in reminders go out this many hours before the deadline (or start).
OPPORTUNITY_REMINDER_LEAD_HOURS = env.int("OPPORTUNITY_REMINDER_LEAD_HOURS", default=24)

# ---------------------------------------------------------------------------
# Live: disabled (default) | livekit   (fake = dev/tests only)
# Video goes through the media server (SFU), never through Django.
# ---------------------------------------------------------------------------
LIVE_PROVIDER = env("LIVE_PROVIDER", default="disabled")
LIVEKIT_URL = env("LIVEKIT_URL", default="")  # e.g. wss://live.example.com
LIVEKIT_API_URL = env("LIVEKIT_API_URL", default="")  # only if Django reaches LiveKit at another address than the app
LIVEKIT_API_KEY = env("LIVEKIT_API_KEY", default="")
LIVEKIT_API_SECRET = env("LIVEKIT_API_SECRET", default="")
LIVE_TOKEN_TTL_SECONDS = env.int("LIVE_TOKEN_TTL_SECONDS", default=600)
LIVE_MAX_HOURS = env.int("LIVE_MAX_HOURS", default=4)
LIVE_REMINDER_LEAD_MINUTES = env.int("LIVE_REMINDER_LEAD_MINUTES", default=15)
LIVE_CHAT_RETENTION_DAYS = env.int("LIVE_CHAT_RETENTION_DAYS", default=30)

# ---------------------------------------------------------------------------
# Moderation
# ---------------------------------------------------------------------------
MODERATION_APPEAL_DAYS = env.int("MODERATION_APPEAL_DAYS", default=30)
# Reported text is kept as evidence, then cleared this long after the report is resolved.
MODERATION_SNAPSHOT_RETENTION_DAYS = env.int("MODERATION_SNAPSHOT_RETENTION_DAYS", default=90)

# ---------------------------------------------------------------------------
# Data export ("Download your data")
# ---------------------------------------------------------------------------
DATA_EXPORT_TTL_DAYS = env.int("DATA_EXPORT_TTL_DAYS", default=7)  # archive deleted after this
DATA_EXPORT_COOLDOWN_HOURS = env.int("DATA_EXPORT_COOLDOWN_HOURS", default=24)

# ---------------------------------------------------------------------------
# Age rules (apps/accounts/age.py). Review per market: some require higher minimums.
# ---------------------------------------------------------------------------
MIN_SIGNUP_AGE = env.int("MIN_SIGNUP_AGE", default=13)
ADULT_AGE = env.int("ADULT_AGE", default=18)  # under this: teen protections
LIVE_MIN_AGE = env.int("LIVE_MIN_AGE", default=16)
AURI_MIN_AGE = env.int("AURI_MIN_AGE", default=18)

# ---------------------------------------------------------------------------
# Observability (common/observability.py, docs/OPERATIONS.md)
# ---------------------------------------------------------------------------
SENTRY_DSN = env("SENTRY_DSN", default="")  # empty = no error tracking
SENTRY_ENVIRONMENT = env("SENTRY_ENVIRONMENT", default="development")
SENTRY_TRACES_SAMPLE_RATE = env.float("SENTRY_TRACES_SAMPLE_RATE", default=0.0)
APP_RELEASE = env("APP_RELEASE", default="")  # e.g. the git SHA, set by the deploy
METRICS_ENABLED = env.bool("METRICS_ENABLED", default=False)
METRICS_TOKEN = env("METRICS_TOKEN", default="")  # Prometheus scrapes /metrics with this bearer token

from common.observability import init_sentry  # noqa: E402

init_sentry(
    SENTRY_DSN,
    environment=SENTRY_ENVIRONMENT,
    release=APP_RELEASE,
    traces_sample_rate=SENTRY_TRACES_SAMPLE_RATE,
)

# ---------------------------------------------------------------------------
# Web account deletion (/account/delete/, the link Google Play requires).
# The retention numbers are shown to users: keep them in line with the real backup
# lifecycle rule and log retention (docs/OPERATIONS.md).
# ---------------------------------------------------------------------------
SUPPORT_EMAIL = env("SUPPORT_EMAIL", default="support@vyra.local")
SUPPORT_RETENTION_DAYS = env.int("SUPPORT_RETENTION_DAYS", default=365)  # closed problem reports
BACKUP_RETENTION_DAYS = env.int("BACKUP_RETENTION_DAYS", default=35)
LOG_RETENTION_DAYS = env.int("LOG_RETENTION_DAYS", default=30)
WEB_DELETE_MAX_ATTEMPTS = env.int("WEB_DELETE_MAX_ATTEMPTS", default=5)  # per IP and per login, per 15 minutes

# ---------------------------------------------------------------------------
# Search and explore (apps/search, ADR-032)
# ---------------------------------------------------------------------------
EXPLORE_WINDOW_DAYS = env.int("EXPLORE_WINDOW_DAYS", default=14)  # For You / topics consider posts this recent
EXPLORE_CANDIDATES = env.int("EXPLORE_CANDIDATES", default=600)  # posts scored per ranking
EXPLORE_CACHE_SECONDS = env.int("EXPLORE_CACHE_SECONDS", default=300)  # ranked order kept so pages are stable
TRENDING_WINDOW_HOURS = env.int("TRENDING_WINDOW_HOURS", default=48)
# A hashtag trends only if this many different accounts use it.
TRENDING_MIN_ACCOUNTS = env.int("TRENDING_MIN_ACCOUNTS", default=3)

# Home and Reels ranking (apps/recommendations, ADR-034)
HOME_CANDIDATES = env.int("HOME_CANDIDATES", default=500)  # newest posts from you + people you follow, ranked
HOME_AUTHOR_SPACING = env.int("HOME_AUTHOR_SPACING", default=3)  # one account at most once in any 3 posts
REELS_WINDOW_DAYS = env.int("REELS_WINDOW_DAYS", default=30)

# Views and shares (apps/insights, ADR-036)
VIEW_RETENTION_DAYS = env.int("VIEW_RETENTION_DAYS", default=90)  # who-viewed-what is deleted after this
SEEN_DEMOTION_DAYS = env.int("SEEN_DEMOTION_DAYS", default=7)  # posts seen this recently rank lower
# Link handed to the share sheet. Use an https App Link in production so it opens VYRA.
POST_SHARE_URL = env("POST_SHARE_URL", default="vyra://posts/{id}")
USAGE_RETENTION_DAYS = env.int("USAGE_RETENTION_DAYS", default=90)  # time-spent totals per day

# Anti-spam checks on everything people write (apps/antispam, ADR-045)
ANTISPAM_ENABLED = env.bool("ANTISPAM_ENABLED", default=True)
ANTISPAM_MAX_LINKS = env.int("ANTISPAM_MAX_LINKS", default=3)  # per post, comment or message
ANTISPAM_MAX_MENTIONS = env.int("ANTISPAM_MAX_MENTIONS", default=15)
ANTISPAM_NEW_ACCOUNT_HOURS = env.int("ANTISPAM_NEW_ACCOUNT_HOURS", default=24)
ANTISPAM_NEW_ACCOUNT_LINKS_PER_HOUR = env.int("ANTISPAM_NEW_ACCOUNT_LINKS_PER_HOUR", default=5)
ANTISPAM_REPEAT_LIMIT = env.int("ANTISPAM_REPEAT_LIMIT", default=3)  # same text this many times, then stopped
ANTISPAM_REPEAT_WINDOW_SECONDS = env.int("ANTISPAM_REPEAT_WINDOW_SECONDS", default=600)
ANTISPAM_REPEAT_MIN_CHARS = env.int("ANTISPAM_REPEAT_MIN_CHARS", default=12)  # "thanks!" may repeat freely
ANTISPAM_STRIKES_TO_REPORT = env.int("ANTISPAM_STRIKES_TO_REPORT", default=5)  # per 24 hours
ANTISPAM_SIGNAL_RETENTION_DAYS = env.int("ANTISPAM_SIGNAL_RETENTION_DAYS", default=90)

# Product analytics: anonymous daily totals only (apps/analytics, ADR-047)
ANALYTICS_ENABLED = env.bool("ANALYTICS_ENABLED", default=True)
# Key for the once-a-day active-user markers in the cache; defaults to DJANGO_SECRET_KEY.
ANALYTICS_SALT = env("ANALYTICS_SALT", default="")
