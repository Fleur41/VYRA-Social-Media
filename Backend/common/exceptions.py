"""
Consistent error schema for every API error:

    {"error": {"code": "not_found", "message": "...", "details": {...}}}
"""

from django.core.exceptions import PermissionDenied as DjangoPermissionDenied
from django.http import Http404
from rest_framework import exceptions, status
from rest_framework.response import Response
from rest_framework.views import exception_handler


def vyra_exception_handler(exc, context):
    if isinstance(exc, Http404):
        exc = exceptions.NotFound()
    elif isinstance(exc, DjangoPermissionDenied):
        exc = exceptions.PermissionDenied()

    response = exception_handler(exc, context)
    if response is None:
        return None  # Let Django return a 500; it is logged by Django.

    if isinstance(exc, exceptions.ValidationError):
        code = "validation_error"
        message = "One or more fields are invalid."
        details = response.data
    else:
        detail = response.data.get("detail", response.data) if isinstance(response.data, dict) else response.data
        code = getattr(detail, "code", None) or getattr(exc, "default_code", "error")
        message = str(detail)
        details = {k: v for k, v in response.data.items() if k != "detail"} if isinstance(response.data, dict) else {}

    response.data = {"error": {"code": code, "message": message, "details": details}}
    return response


class Conflict(exceptions.APIException):
    status_code = status.HTTP_409_CONFLICT
    default_detail = "The request conflicts with the current state of the resource."
    default_code = "conflict"


def error_response(code, message, http_status, details=None):
    return Response({"error": {"code": code, "message": message, "details": details or {}}}, status=http_status)
