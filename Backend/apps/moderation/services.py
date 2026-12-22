import logging
from datetime import timedelta

from django.apps import apps as django_apps
from django.conf import settings
from django.core import signing
from django.db import transaction
from django.db.models import F, Q
from django.utils import timezone
from rest_framework.exceptions import PermissionDenied, ValidationError

from common.exceptions import Conflict

from . import targets
from .models import Appeal, ModerationAction, Report

logger = logging.getLogger(__name__)
T, K, RS = Report.TargetType, ModerationAction.Kind, Report.Status

MODEL_FOR = {
    T.POST: "posts.Post",
    T.COMMENT: "interactions.Comment",
    T.USER: "accounts.User",
    T.COMMUNITY: "communities.Community",
    T.COMMUNITY_POST: "communities.CommunityPost",
    T.COMMUNITY_COMMENT: "communities.CommunityComment",
    T.LIVE: "live.LiveSession",
    T.LIVE_COMMENT: "live.LiveComment",
    T.OPPORTUNITY: "opportunities.Opportunity",
    T.AURI_MESSAGE: "auri.AuriMessage",
    T.MESSAGE: "messaging.Message",
    T.STORY: "stories.Story",
}
REMOVED_BY_VYRA = "Removed by VYRA moderators."


# --- filing reports -------------------------------------------------------------


def _open_reports_for(target_type, target_id):
    return Report.objects.filter(target_type=target_type, target_id=target_id, status__in=[RS.OPEN, RS.REVIEWING])


@transaction.atomic
def file_report(reporter, target, reason, details="", *, is_automatic=False):
    """File a report. Reporting the same thing twice while it's open returns the first report."""
    target_id = target.obj.pk
    if reporter is not None:
        existing = _open_reports_for(target.type, target_id).filter(reporter=reporter).first()
        if existing:
            return existing
    return Report.objects.create(
        reporter=reporter,
        is_automatic=is_automatic,
        target_type=target.type,
        target_id=target_id,
        reported_user=target.responsible,
        reason=reason,
        details=details,
        content_snapshot=target.snapshot,
        **({targets.FIELD_FOR[target.type]: target.obj} if target.type != T.USER else {}),
    )


def report_auri_reply(user, message, note=""):
    """AURI feedback 'report' lands in the same staff queue as every other report."""
    target = targets.resolve(user, T.AURI_MESSAGE, message.pk)
    return file_report(user, target, Report.Reason.HARMFUL_AI, note)


def file_automatic_report(target_type, obj, reason, details):
    responsible, snapshot = targets.describe(target_type, obj)
    target = targets.Target(target_type, obj, responsible, (snapshot or "")[: targets.SNAPSHOT_LIMIT])
    return file_report(None, target, reason, details, is_automatic=True)


# --- enforcement helpers --------------------------------------------------------


def load(target_type, target_id):
    """The object a report or action points at, ignoring visibility (staff side)."""
    if not target_type or not target_id:
        return None
    model = django_apps.get_model(MODEL_FOR[target_type])
    return model.objects.filter(pk=target_id).first()


def _remove(target_type, obj, moderator):
    now = timezone.now()
    if target_type == T.POST:
        obj.removed_at = now
        obj.save(update_fields=["removed_at", "updated_at"])
    elif target_type == T.COMMENT:
        if obj.removed_at is None:
            obj.removed_at = now
            obj.save(update_fields=["removed_at", "updated_at"])
            obj.post.__class__.objects.filter(pk=obj.post_id, comment_count__gt=0).update(
                comment_count=F("comment_count") - 1
            )
    elif target_type == T.COMMUNITY:
        obj.is_suspended = True
        obj.save(update_fields=["is_suspended", "updated_at"])
    elif target_type in (T.COMMUNITY_POST, T.COMMUNITY_COMMENT):
        from apps.communities.models import CommunityPost

        if obj.removed_at is None:
            obj.removed_at, obj.removed_by, obj.removal_reason = now, moderator, REMOVED_BY_VYRA
            fields = ["removed_at", "removed_by", "removal_reason", "updated_at"]
            if target_type == T.COMMUNITY_POST:
                obj.is_pinned = False
                fields.append("is_pinned")
            obj.save(update_fields=fields)
            if target_type == T.COMMUNITY_COMMENT:
                CommunityPost.objects.filter(pk=obj.post_id, comment_count__gt=0).update(
                    comment_count=F("comment_count") - 1
                )
    elif target_type == T.LIVE:
        _end_live(obj)
    elif target_type == T.LIVE_COMMENT:
        from apps.live import events

        if obj.removed_at is None:
            obj.removed_at = now
            obj.save(update_fields=["removed_at", "updated_at"])
            events.comment_removed(obj)
    elif target_type == T.OPPORTUNITY:
        obj.status, obj.removal_reason = obj.Status.REMOVED, REMOVED_BY_VYRA
        obj.save(update_fields=["status", "removal_reason", "updated_at"])
    elif target_type == T.STORY:
        if obj.removed_at is None:
            obj.removed_at = now
            obj.save(update_fields=["removed_at", "updated_at"])
    elif target_type == T.MESSAGE:
        # Same as the sender unsending it: gone for everyone in the chat. The report's snapshot
        # keeps the text for the appeal, so this one can't be restored in place.
        from apps.messaging.services import remove_by_moderators

        remove_by_moderators(obj)
    else:
        raise ValidationError({"decision": ["This kind of report has no content to remove."]})


def _restore(target_type, obj):
    """Undo a removal after an overturned appeal. Ended lives stay ended."""
    if obj is None:
        return
    if target_type == T.POST:
        obj.removed_at = None
        obj.save(update_fields=["removed_at", "updated_at"])
    elif target_type == T.COMMENT and obj.removed_at:
        obj.removed_at = None
        obj.save(update_fields=["removed_at", "updated_at"])
        obj.post.__class__.objects.filter(pk=obj.post_id).update(comment_count=F("comment_count") + 1)
    elif target_type == T.COMMUNITY:
        obj.is_suspended = False
        obj.save(update_fields=["is_suspended", "updated_at"])
    elif target_type in (T.COMMUNITY_POST, T.COMMUNITY_COMMENT) and obj.removed_at:
        from apps.communities.models import CommunityPost

        obj.removed_at, obj.removed_by, obj.removal_reason = None, None, ""
        obj.save(update_fields=["removed_at", "removed_by", "removal_reason", "updated_at"])
        if target_type == T.COMMUNITY_COMMENT:
            CommunityPost.objects.filter(pk=obj.post_id).update(comment_count=F("comment_count") + 1)
    elif target_type in (T.LIVE_COMMENT, T.STORY):
        obj.removed_at = None
        obj.save(update_fields=["removed_at", "updated_at"])
    elif target_type == T.OPPORTUNITY and obj.status == obj.Status.REMOVED:
        obj.status, obj.removal_reason = obj.Status.CLOSED, ""
        obj.save(update_fields=["status", "removal_reason", "updated_at"])


def _end_live(session):
    from apps.live import services as live
    from apps.live.models import LiveSession

    live.end(None, session, reason=LiveSession.EndReason.MODERATOR)


def active_suspension(user):
    now = timezone.now()
    return (
        ModerationAction.objects.filter(target_user=user, kind=K.SUSPEND, reversed_at__isnull=True)
        .filter(Q(expires_at__isnull=True) | Q(expires_at__gt=now))
        .order_by("-created_at")
        .first()
    )


def _suspend(user):
    from apps.accounts.services import revoke_all_sessions
    from apps.live.models import LiveSession

    user.is_active = False
    user.save(update_fields=["is_active"])
    revoke_all_sessions(user)  # signs out every device immediately
    for session in LiveSession.objects.filter(host=user, status=LiveSession.Status.LIVE):
        _end_live(session)


def _lift(user):
    if not user.is_active and active_suspension(user) is None:
        user.is_active = True
        user.save(update_fields=["is_active"])


def _notify(user):
    """A content-free push: details are only shown in the app."""
    if user is None:
        return
    from apps.notifications.tasks import send_push

    uid = str(user.pk)
    transaction.on_commit(
        lambda: send_push.delay(
            [uid],
            "VYRA",
            "There's an update about your account. Open VYRA to see it.",
            {"type": "moderation", "channel": "account"},
            f"moderation-{uid}",
        )
    )


# --- the staff queue ---------------------------------------------------------------

SUSPENSION_SALT = "moderation.suspension"
SUSPENSION_TOKEN_SECONDS = 30 * 60  # long enough to write an appeal

DECISIONS = ["dismiss", "confirm", "remove_content", "warn", "suspend", "end_live"]


def claim(moderator, report):
    if report.status not in (RS.OPEN, RS.REVIEWING):
        raise Conflict("This report is already resolved.")
    report.status, report.assigned_to = RS.REVIEWING, moderator
    report.save(update_fields=["status", "assigned_to", "updated_at"])
    return report


@transaction.atomic
def resolve_report(moderator, report, decision, *, note="", internal_note="", suspend_days=None):
    """
    dismiss         nothing wrong (publishes a listing held by the automatic check)
    confirm         the report is right but there's nothing to enforce (e.g. a harmful AURI reply, logged for review)
    remove_content  hide the reported content (reversible on appeal)
    warn            a recorded warning to the responsible account
    suspend         sign the account out and block it, for `suspend_days` or until lifted
    end_live        end a live that's on air
    Every open report about the same target is resolved together.
    """
    report = Report.objects.select_for_update().get(pk=report.pk)
    if report.status in (RS.ACTIONED, RS.DISMISSED):
        raise Conflict("This report is already resolved.")
    obj = load(report.target_type, report.target_id)
    user = report.reported_user
    action = None

    if decision == "dismiss":
        if report.target_type == T.OPPORTUNITY and obj and obj.status == obj.Status.UNDER_REVIEW:
            obj.status = obj.Status.OPEN
            obj.save(update_fields=["status", "updated_at"])
    elif decision == "confirm":
        pass
    elif decision in ("remove_content", "end_live"):
        if obj is None:
            raise Conflict("The reported content no longer exists.")
        if decision == "end_live":
            if report.target_type != T.LIVE:
                raise ValidationError({"decision": ["Only lives can be ended."]})
            _end_live(obj)
        else:
            _remove(report.target_type, obj, moderator)
        kind = K.END_LIVE if decision == "end_live" else K.REMOVE_CONTENT
        action = _record(kind, report, moderator, user, note, internal_note)
    elif decision in ("warn", "suspend"):
        if user is None:
            raise ValidationError({"decision": ["There's no account to act on."]})
        if decision == "suspend":
            if user.is_staff or user.is_superuser:
                raise PermissionDenied("Staff accounts are managed in the admin.")
            expires = timezone.now() + timedelta(days=suspend_days) if suspend_days else None
            action = _record(K.SUSPEND, report, moderator, user, note, internal_note, expires_at=expires)
            _suspend(user)
        else:
            action = _record(K.WARN, report, moderator, user, note, internal_note)
    else:
        raise ValidationError({"decision": [f"Choose one of: {', '.join(DECISIONS)}."]})

    final = RS.DISMISSED if decision == "dismiss" else RS.ACTIONED
    _open_reports_for(report.target_type, report.target_id).update(
        status=final, resolved_at=timezone.now(), resolved_by=moderator, updated_at=timezone.now()
    )
    if action is not None:
        logger.info("moderation_action id=%s kind=%s report=%s", action.pk, action.kind, report.pk)
        _notify(action.target_user)
    report.refresh_from_db()
    return report, action


def _record(kind, report, moderator, user, note, internal_note, expires_at=None):
    return ModerationAction.objects.create(
        kind=kind,
        report=report,
        moderator=moderator,
        target_user=user,
        target_type=report.target_type,
        target_id=report.target_id,
        reason=report.reason,
        note=note,
        internal_note=internal_note,
        expires_at=expires_at,
    )


# --- appeals -----------------------------------------------------------------------


def can_appeal(action):
    if action.reversed_at or hasattr(action, "appeal"):
        return False
    return action.created_at >= timezone.now() - timedelta(days=settings.MODERATION_APPEAL_DAYS)


def appeal(user, action, message):
    if action.target_user_id != user.pk:
        raise PermissionDenied()
    if not can_appeal(action):
        raise Conflict("This decision can't be appealed (already appealed, reversed, or the window has closed).")
    return Appeal.objects.create(action=action, user=user, message=message)


@transaction.atomic
def decide_appeal(moderator, appeal_obj, decision, note=""):
    appeal_obj = Appeal.objects.select_for_update().select_related("action").get(pk=appeal_obj.pk)
    if appeal_obj.status != Appeal.Status.OPEN:
        raise Conflict("This appeal was already decided.")
    action = appeal_obj.action
    if action.moderator_id == moderator.pk and not moderator.is_superuser:
        raise PermissionDenied("Another moderator has to review appeals of your own decisions.")
    if decision == "overturn":
        reverse(moderator, action)
        appeal_obj.status = Appeal.Status.OVERTURNED
    elif decision == "uphold":
        appeal_obj.status = Appeal.Status.UPHELD
    else:
        raise ValidationError({"decision": ["Choose 'uphold' or 'overturn'."]})
    appeal_obj.decided_by, appeal_obj.decided_at, appeal_obj.decision_note = moderator, timezone.now(), note
    appeal_obj.save(update_fields=["status", "decided_by", "decided_at", "decision_note", "updated_at"])
    _notify(appeal_obj.user)
    return appeal_obj


def reverse(moderator, action):
    action.reversed_at, action.reversed_by = timezone.now(), moderator
    action.save(update_fields=["reversed_at", "reversed_by", "updated_at"])
    if action.kind == K.REMOVE_CONTENT:
        _restore(action.target_type, load(action.target_type, action.target_id))
    elif action.kind == K.SUSPEND and action.target_user:
        _lift(action.target_user)


def lift_expired_suspensions():
    """Reactivate accounts whose suspensions have all run out."""
    now = timezone.now()
    expired_user_ids = (
        ModerationAction.objects.filter(kind=K.SUSPEND, reversed_at__isnull=True, expires_at__lte=now)
        .values_list("target_user_id", flat=True)
        .distinct()
    )
    from django.contrib.auth import get_user_model

    lifted = 0
    for user in get_user_model().objects.filter(pk__in=list(expired_user_ids), is_active=False):
        _lift(user)
        lifted += int(user.is_active)
    return lifted


def purge_old_snapshots():
    cutoff = timezone.now() - timedelta(days=settings.MODERATION_SNAPSHOT_RETENTION_DAYS)
    return (
        Report.objects.filter(status__in=[RS.ACTIONED, RS.DISMISSED], resolved_at__lt=cutoff)
        .exclude(content_snapshot="")
        .update(content_snapshot="")
    )


def suspension_refusal(user, suspension):
    """
    The 403 details for a sign-in refused because of a suspension. The token stands in for the password or
    the Google sign-in that was just checked, so the app needn't keep either to show why and take an appeal.
    """
    until = suspension.expires_at.isoformat() if suspension.expires_at else "until lifted"
    return (
        f"This account is suspended ({until}). See moderation/suspension/ for details and to appeal.",
        {"suspension_token": signing.dumps(str(user.pk), salt=SUSPENSION_SALT)},
    )


def suspended_account_by_token(token):
    """(user, suspension) for a fresh token while the account is still suspended; else (None, None)."""
    from django.contrib.auth import get_user_model

    try:
        user_id = signing.loads(token, salt=SUSPENSION_SALT, max_age=SUSPENSION_TOKEN_SECONDS)
    except signing.BadSignature:  # expired ones too
        return None, None
    user = get_user_model().objects.filter(pk=user_id, is_active=False).first()
    suspension = active_suspension(user) if user else None
    return (user, suspension) if suspension else (None, None)


def suspended_account(login, password):
    """
    (user, suspension) when the credentials are right and the account is suspended; else (None, None).
    Lets suspended people see why and appeal without an active session. Same timing either way.
    """
    from django.contrib.auth import get_user_model

    User = get_user_model()
    login = login.strip().lower()
    lookup = Q(email__iexact=login) if "@" in login else Q(username__iexact=login)
    user = User.objects.filter(lookup, is_active=False).first()
    if user is None:
        User().set_password(password)  # spend the same hashing time as a real check
        return None, None
    if not user.check_password(password):
        return None, None
    suspension = active_suspension(user)
    return (user, suspension) if suspension else (None, None)
