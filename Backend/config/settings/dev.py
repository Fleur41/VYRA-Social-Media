"""Local development settings. Never use in staging/production."""

from .base import *  # noqa: F401,F403
from .base import build_mailers, env

DEBUG = env.bool("DJANGO_DEBUG", default=True)
ALLOWED_HOSTS = env.list("DJANGO_ALLOWED_HOSTS", default=["localhost", "127.0.0.1", "10.0.2.2"])
ALLOWED_HOSTS += ["api", "host.docker.internal"]  # LiveKit webhooks from its container

# Print emails (password reset links) to the console in development.
MAILERS = build_mailers(env("EMAIL_BACKEND", default="django.core.mail.backends.console.EmailBackend"))

# Allow running without Redis locally; docker-compose sets USE_REDIS_CACHE=true.
if not env.bool("USE_REDIS_CACHE", default=False):
    CACHES = {"default": {"BACKEND": "django.core.cache.backends.locmem.LocMemCache"}}

ALLOW_FAKE_PROVIDERS = True

# Local demo AURI unless a real provider is configured in .env.
AURI_PROVIDER = env("AURI_PROVIDER", default="fake")
