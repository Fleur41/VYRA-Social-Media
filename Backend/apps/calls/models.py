"""
Call metadata only. Audio/video never touches Django: peers connect over
WebRTC (STUN/TURN), and Django relays the signaling (offer/answer/ICE) over
the WebSocket gateway. See docs/ARCHITECTURE.md (ADR-016).
"""

from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


class CallSession(TimeStampedModel):
    class Kind(models.TextChoices):
        AUDIO = "audio", "Audio"
        VIDEO = "video", "Video"

    class Status(models.TextChoices):
        RINGING = "ringing", "Ringing"
        ACTIVE = "active", "Active"
        ENDED = "ended", "Ended"
        MISSED = "missed", "Missed"  # nobody answered / caller hung up while ringing
        DECLINED = "declined", "Declined"

    conversation = models.ForeignKey("messaging.Conversation", on_delete=models.CASCADE, related_name="calls")
    initiator = models.ForeignKey(settings.AUTH_USER_MODEL, null=True, on_delete=models.SET_NULL, related_name="+")
    kind = models.CharField(max_length=10, choices=Kind.choices)
    status = models.CharField(max_length=10, choices=Status.choices, default=Status.RINGING, db_index=True)
    answered_at = models.DateTimeField(null=True, blank=True)
    ended_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        constraints = [
            # At most one live call per conversation.
            models.UniqueConstraint(
                fields=["conversation"],
                condition=models.Q(status__in=["ringing", "active"]),
                name="one_live_call_per_conversation",
            )
        ]

    @property
    def is_live(self):
        return self.status in (self.Status.RINGING, self.Status.ACTIVE)


class CallParticipant(models.Model):
    class State(models.TextChoices):
        INVITED = "invited", "Invited"
        JOINED = "joined", "Joined"
        DECLINED = "declined", "Declined"
        LEFT = "left", "Left"

    call = models.ForeignKey(CallSession, on_delete=models.CASCADE, related_name="participants")
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="call_participations")
    state = models.CharField(max_length=10, choices=State.choices, default=State.INVITED)
    joined_at = models.DateTimeField(null=True, blank=True)
    left_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["call", "user"], name="unique_call_participant")]

    def __str__(self):
        return f"{self.user_id} in {self.call_id}: {self.state}"
