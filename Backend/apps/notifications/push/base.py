import logging
from dataclasses import dataclass, field

logger = logging.getLogger(__name__)


@dataclass(frozen=True)
class PushMessage:
    title: str
    body: str
    data: dict = field(default_factory=dict)  # string values only (FCM requirement)
    collapse_key: str = ""  # e.g. one notification per conversation
    # The Android app writes the text in its own language and shows nothing after signing out, so the
    # phone must hand the push to the app instead of showing it. Title and body go along as a fallback.
    data_only: bool = False
    # Dropped by Firebase if the phone can't be reached in time, e.g. a call that has stopped ringing.
    ttl_seconds: int | None = None


@dataclass
class SendResult:
    sent: int = 0
    invalid_tokens: list = field(default_factory=list)  # remove these devices
    failed: int = 0


class PushProvider:
    name = "base"

    def send(self, tokens, message: PushMessage) -> SendResult:
        raise NotImplementedError


class DisabledPushProvider(PushProvider):
    """No push configured: nothing is sent, and we say so in the logs."""

    name = "disabled"

    def send(self, tokens, message):
        logger.info("push_skipped provider=disabled devices=%d", len(tokens))
        return SendResult()


class FakePushProvider(PushProvider):
    """Records messages in memory for tests. Tokens starting with 'bad' are 'unregistered'."""

    name = "fake"
    outbox: list = []

    def send(self, tokens, message):
        result = SendResult()
        for token in tokens:
            if token.startswith("bad"):
                result.invalid_tokens.append(token)
            else:
                FakePushProvider.outbox.append((token, message))
                result.sent += 1
        return result
