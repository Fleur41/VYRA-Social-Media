"""
Firebase Cloud Messaging HTTP v1.

Configure with a service-account JSON (never committed):
    PUSH_PROVIDER=fcm
    FCM_PROJECT_ID=<firebase project id>
    FCM_SERVICE_ACCOUNT_FILE=/run/secrets/fcm.json
"""

import logging

import httpx
from django.conf import settings
from django.core.exceptions import ImproperlyConfigured

from .base import PushMessage, PushProvider, SendResult

logger = logging.getLogger(__name__)
SCOPES = ["https://www.googleapis.com/auth/firebase.messaging"]
TIMEOUT = httpx.Timeout(10.0, connect=3.0)


class FCMProvider(PushProvider):
    name = "fcm"

    def __init__(self, project_id, credentials, transport=None):
        self.project_id = project_id
        self.credentials = credentials
        self.transport = transport

    @classmethod
    def from_settings(cls):
        if not settings.FCM_PROJECT_ID or not settings.FCM_SERVICE_ACCOUNT_FILE:
            raise ImproperlyConfigured(
                "FCM_PROJECT_ID and FCM_SERVICE_ACCOUNT_FILE are required for PUSH_PROVIDER=fcm."
            )
        from google.oauth2 import service_account

        creds = service_account.Credentials.from_service_account_file(settings.FCM_SERVICE_ACCOUNT_FILE, scopes=SCOPES)
        return cls(settings.FCM_PROJECT_ID, creds)

    def _access_token(self):
        if not self.credentials.valid:
            from google.auth.transport.requests import Request

            self.credentials.refresh(Request())
        return self.credentials.token

    def _payload(self, token, message: PushMessage):
        data = {k: str(v) for k, v in message.data.items()}
        if message.data_only:
            # `tag` instead of collapse_key: the app replaces the older notification itself. Firebase
            # only keeps four different collapse keys for a phone that is offline.
            data |= {"title": message.title, "body": message.body}
            if message.collapse_key:
                data["tag"] = message.collapse_key
            android = {"priority": "HIGH"}
            if message.ttl_seconds is not None:
                android["ttl"] = f"{message.ttl_seconds}s"
            return {"message": {"token": token, "data": data, "android": android}}
        android = {"priority": "HIGH", "notification": {"channel_id": message.data.get("channel", "general")}}
        if message.ttl_seconds is not None:
            android["ttl"] = f"{message.ttl_seconds}s"
        if message.collapse_key:
            android["collapse_key"] = message.collapse_key
            android["notification"]["tag"] = message.collapse_key
        return {
            "message": {
                "token": token,
                "notification": {"title": message.title, "body": message.body},
                "data": data,
                "android": android,
            }
        }

    def send(self, tokens, message):
        result = SendResult()
        url = f"https://fcm.googleapis.com/v1/projects/{self.project_id}/messages:send"
        headers = {"Authorization": f"Bearer {self._access_token()}"}
        with httpx.Client(timeout=TIMEOUT, transport=self.transport) as client:
            for token in tokens:
                try:
                    res = client.post(url, json=self._payload(token, message), headers=headers)
                except httpx.HTTPError:
                    result.failed += 1
                    continue
                if res.status_code == 200:
                    result.sent += 1
                elif res.status_code in (404, 400) and _is_unregistered(res):
                    result.invalid_tokens.append(token)
                else:
                    result.failed += 1
                    logger.warning("fcm_send_failed status=%s", res.status_code)
        return result


def _is_unregistered(response):
    """
    Only when FCM blames the token itself. INVALID_ARGUMENT also means a bad message (too large, a
    reserved data key); treating that as a dead token would delete every recipient's device.
    """
    try:
        details = response.json().get("error", {}).get("details", [])
    except ValueError:
        return False
    if any(d.get("errorCode") == "UNREGISTERED" for d in details):
        return True
    return any(v.get("field") == "message.token" for d in details for v in d.get("fieldViolations", []))
