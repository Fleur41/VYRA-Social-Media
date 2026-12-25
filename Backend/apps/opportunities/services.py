import logging

from django.db import IntegrityError, transaction
from django.db.models import F
from django.utils import timezone
from rest_framework.exceptions import PermissionDenied, ValidationError

from apps.communities.selectors import is_active_member
from apps.social_graph.selectors import is_blocked_between
from common.exceptions import Conflict

from .models import Opportunity, OpportunityResponse, SavedOpportunity
from .safety import scam_flags
from .signals import held_for_review

logger = logging.getLogger(__name__)
S = Opportunity.Status
SCREENED = ("title", "description", "compensation")


def _screen(opp):
    """Hold listings that match a scam pattern for staff review, closed ones too: they can be reopened."""
    flags = scam_flags(*(getattr(opp, name) for name in SCREENED))
    opp.review_flags = flags
    if flags and opp.status in (S.OPEN, S.CLOSED):
        opp.status = S.UNDER_REVIEW
    return bool(flags)


def _after_screen(opp, flagged):
    if flagged:
        logger.info("opportunity_held_for_review id=%s flags=%s", opp.pk, ",".join(opp.review_flags))
        # Same transaction: the hold and its queue entry are saved together or not at all.
        held_for_review.send(Opportunity, opportunity=opp, flags=list(opp.review_flags))


@transaction.atomic
def create_opportunity(organizer, *, community=None, **fields):
    if community is not None and not is_active_member(organizer, community):
        raise PermissionDenied("Join this community before posting opportunities in it.")
    from apps.antispam.checks import screen

    screen(organizer, f"{fields.get('title', '')}\n{fields.get('description', '')}", "opportunity")
    opp = Opportunity(organizer=organizer, community=community, **fields)
    flagged = _screen(opp)
    opp.save()
    _after_screen(opp, flagged)
    return opp


def _require_organizer(user, opp):
    if opp.organizer_id != user.pk:
        raise PermissionDenied("Only the organizer can change this listing.")


@transaction.atomic
def update_opportunity(user, opp, **fields):
    _require_organizer(user, opp)
    if opp.status == S.REMOVED:
        raise Conflict("This listing was removed by moderators and can't be edited.")
    was_held = opp.status == S.UNDER_REVIEW
    due = opp.apply_by or opp.starts_at
    words = [getattr(opp, name) for name in SCREENED]
    for name, value in fields.items():
        setattr(opp, name, value)
    # Only new words are checked: a new date doesn't undo a moderator's approval.
    # A held listing stays held after edits: removing the trigger words isn't an approval.
    flagged = words != [getattr(opp, name) for name in SCREENED] and _screen(opp)
    opp.save()
    if flagged and not was_held:
        _after_screen(opp, flagged)
    if (opp.apply_by or opp.starts_at) != due:
        # Those reminded of the old date are reminded of the new one too.
        SavedOpportunity.objects.filter(opportunity=opp, reminded_at__isnull=False).update(reminded_at=None)
    return opp


def set_open(user, opp, is_open):
    _require_organizer(user, opp)
    if opp.status not in (S.OPEN, S.CLOSED):
        raise Conflict("This listing is waiting for review or was removed.")
    opp.status = S.OPEN if is_open else S.CLOSED
    opp.save(update_fields=["status", "updated_at"])
    return opp


def delete_opportunity(user, opp):
    _require_organizer(user, opp)
    opp.delete()


@transaction.atomic
def save(user, opp, remind=False):
    try:
        with transaction.atomic():
            saved = SavedOpportunity.objects.create(user=user, opportunity=opp, remind=remind)
    except IntegrityError:
        saved = SavedOpportunity.objects.get(user=user, opportunity=opp)
        if saved.remind != remind:
            saved.remind, saved.reminded_at = remind, None
            saved.save(update_fields=["remind", "reminded_at", "updated_at"])
        return saved
    Opportunity.objects.filter(pk=opp.pk).update(save_count=F("save_count") + 1)
    return saved


@transaction.atomic
def unsave(user, opp):
    if SavedOpportunity.objects.filter(user=user, opportunity=opp).delete()[0]:
        Opportunity.objects.filter(pk=opp.pk, save_count__gt=0).update(save_count=F("save_count") - 1)


@transaction.atomic
def respond(user, opp, message=""):
    if opp.organizer_id == user.pk:
        raise ValidationError({"detail": "This is your own listing."})
    if opp.status != S.OPEN:
        raise Conflict("This listing isn't taking responses.")
    if opp.apply_by and opp.apply_by < timezone.now():
        raise Conflict("The deadline for this listing has passed.")
    if is_blocked_between(user, opp.organizer):
        raise PermissionDenied("You can't respond to this listing.")
    response, created = OpportunityResponse.objects.get_or_create(
        opportunity=opp, user=user, defaults={"message": message}
    )
    if not created:
        if response.status == OpportunityResponse.Status.SENT:
            return response
        response.status, response.message = OpportunityResponse.Status.SENT, message
        response.save(update_fields=["status", "message", "updated_at"])
    Opportunity.objects.filter(pk=opp.pk).update(response_count=F("response_count") + 1)
    from apps.notifications.models import Notification
    from apps.notifications.services import notify

    # The note itself stays in the listing's responses; the notification only says who.
    notify(recipient=opp.organizer, actor=user, verb=Notification.Verb.OPPORTUNITY_RESPONSE, opportunity=opp)
    return response


@transaction.atomic
def withdraw(user, opp):
    updated = OpportunityResponse.objects.filter(
        opportunity=opp, user=user, status=OpportunityResponse.Status.SENT
    ).update(status=OpportunityResponse.Status.WITHDRAWN, updated_at=timezone.now())
    if updated:
        Opportunity.objects.filter(pk=opp.pk, response_count__gt=0).update(response_count=F("response_count") - 1)
        from apps.notifications.models import Notification
        from apps.notifications.services import withdraw as withdraw_notification

        withdraw_notification(verbs=[Notification.Verb.OPPORTUNITY_RESPONSE], actor=user, opportunity=opp)
