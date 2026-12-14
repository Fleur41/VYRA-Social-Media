from datetime import timedelta

from django.conf import settings
from django.db import IntegrityError, transaction
from django.utils import timezone
from rest_framework.exceptions import NotFound, PermissionDenied, ValidationError

from apps.messaging.models import Conversation, Membership
from apps.social_graph.selectors import is_blocked_between
from common.exceptions import Conflict

from . import events
from .models import CallParticipant, CallSession

P = CallParticipant.State
S = CallSession.Status


def get_call_for(user, call_id, lock=False):
    """The call, if the user participates in it; otherwise 404."""
    qs = CallSession.objects.select_related("conversation", "initiator")
    if lock:
        qs = qs.select_for_update(of=("self",))  # lock only the call row (initiator is a nullable join)
    call = qs.filter(pk=call_id, participants__user=user).first()
    if call is None:
        raise NotFound("Call not found.")
    return call


@transaction.atomic
def start_call(membership, kind):
    caller, conversation = membership.user, membership.conversation
    if membership.status != Membership.Status.ACTIVE:
        raise PermissionDenied("Accept this message request first.")
    others = list(
        Membership.objects.filter(conversation=conversation, status=Membership.Status.ACTIVE)
        .exclude(user=caller)
        .select_related("user")
    )
    if conversation.kind == Conversation.Kind.DIRECT:
        # Calls are only between people who accepted the chat (no cold calls from requests).
        if len(others) != 1 or is_blocked_between(caller, others[0].user) or not others[0].user.is_active:
            raise PermissionDenied("You can't call this account.")
    else:
        others = [m for m in others if m.user.is_active and not is_blocked_between(caller, m.user)]
        if not others:
            raise ValidationError({"detail": "There's nobody to call."})
        if len(others) + 1 > settings.CALL_MAX_PARTICIPANTS:
            raise ValidationError({"detail": f"Group calls support up to {settings.CALL_MAX_PARTICIPANTS} people."})
    try:
        with transaction.atomic():
            call = CallSession.objects.create(conversation=conversation, initiator=caller, kind=kind)
    except IntegrityError as exc:
        raise Conflict("A call is already in progress in this chat.") from exc
    now = timezone.now()
    CallParticipant.objects.create(call=call, user=caller, state=P.JOINED, joined_at=now)
    CallParticipant.objects.bulk_create([CallParticipant(call=call, user=m.user) for m in others])
    events.call_incoming(call, [m for m in others if not m.is_muted], caller)
    return call


def _finish(call, status):
    call.status = status
    call.ended_at = timezone.now()
    call.save(update_fields=["status", "ended_at", "updated_at"])
    now = timezone.now()
    call.participants.filter(state=P.JOINED).update(state=P.LEFT, left_at=now)


def _reconcile(call):
    """Derive the call status from participant states after any change."""
    states = list(call.participants.values_list("state", flat=True))
    joined, invited = states.count(P.JOINED), states.count(P.INVITED)
    if call.status == S.RINGING:
        if joined >= 2:
            call.status, call.answered_at = S.ACTIVE, timezone.now()
            call.save(update_fields=["status", "answered_at", "updated_at"])
        elif joined == 0:
            _finish(call, S.MISSED)  # caller hung up before anyone answered
        elif invited == 0:
            _finish(call, S.DECLINED)  # everyone declined
    elif call.status == S.ACTIVE and joined < 2 and invited == 0:
        _finish(call, S.ENDED)
    elif call.status == S.ACTIVE and joined == 0:
        _finish(call, S.ENDED)


def _participant(call, user):
    return call.participants.get(user=user)


@transaction.atomic
def accept(user, call_id):
    call = get_call_for(user, call_id, lock=True)
    if not call.is_live:
        raise Conflict("This call has ended.")
    me = _participant(call, user)
    if me.state == P.JOINED:
        return call
    if me.state != P.INVITED and call.conversation.kind == Conversation.Kind.DIRECT:
        raise Conflict("You already left this call.")
    me.state, me.joined_at, me.left_at = P.JOINED, timezone.now(), None  # groups: re-join allowed
    me.save(update_fields=["state", "joined_at", "left_at"])
    _reconcile(call)
    events.call_updated(call, answered_by=user)
    return call


@transaction.atomic
def decline(user, call_id):
    call = get_call_for(user, call_id, lock=True)
    me = _participant(call, user)
    if not call.is_live or me.state != P.INVITED:
        raise Conflict("There's no incoming call to decline.")
    me.state = P.DECLINED
    me.save(update_fields=["state"])
    _reconcile(call)
    events.call_updated(call, answered_by=user)
    return call


@transaction.atomic
def leave(user, call_id):
    """Hang up (or cancel, if you're the caller and nobody answered yet)."""
    call = get_call_for(user, call_id, lock=True)
    if not call.is_live:
        return call
    me = _participant(call, user)
    if me.state == P.JOINED:
        me.state, me.left_at = P.LEFT, timezone.now()
        me.save(update_fields=["state", "left_at"])
    elif me.state == P.INVITED:
        me.state = P.DECLINED
        me.save(update_fields=["state"])
    if call.conversation.kind == Conversation.Kind.DIRECT and call.status == S.ACTIVE:
        _finish(call, S.ENDED)  # 1:1: either side hanging up ends it
    else:
        _reconcile(call)
    events.call_updated(call)
    return call


def expire_unanswered(now=None):
    """Ringing calls nobody answered within CALL_RING_SECONDS become 'missed'."""
    cutoff = (now or timezone.now()) - timedelta(seconds=settings.CALL_RING_SECONDS)
    expired = 0
    for call_id in CallSession.objects.filter(status=S.RINGING, created_at__lt=cutoff).values_list("pk", flat=True):
        with transaction.atomic():
            call = CallSession.objects.select_for_update().get(pk=call_id)
            if call.status != S.RINGING:
                continue
            _finish(call, S.MISSED)
            events.call_updated(call)
            expired += 1
    return expired
