"""OpenAPI helpers for drf-spectacular."""

from drf_spectacular.contrib.rest_framework_simplejwt import SimpleJWTScheme


class VyraJWTScheme(SimpleJWTScheme):
    target_class = "apps.accounts.authentication.VyraJWTAuthentication"
    name = "jwtAuth"
