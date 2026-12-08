"""
Messaging writes. Rules enforced here (server-side, never trusted to the app):
- blocked users can't message each other or share a group
- DMs from people the recipient doesn't follow land in "requests"
- while a request is pending the sender may send at most REQUEST_MESSAGE_LIMIT messages
- only members can read/send; only admins manage groups; unsend within UNSEND_WINDOW
"""

from datetime import timedelta

from django.conf import settings
from django.contrib.auth import get_user_model
from django.core.exceptions import ValidationError as DjangoValidationError
from django.db import IntegrityError, transaction
from django.utils import timezone
from rest_framework.exceptions import NotFound, PermissionDenied, ValidationError

from apps.posts.selectors import get_visible_post_or_none
from apps.social_graph.selectors import is_blocked_between, is_following
from common.validators import strip_image_metadata, validate_image_file, validate_video_file

from .models import Attachment, Conversation, Membership, Message, MessageHide, MessageReaction

User = get_user_model()

REQUEST_MESSAGE_LIMIT = 3
UNSEND_WINDOW = timedelta(minutes=15)
MAX_GROUP_MEMBERS = 64
ALLOWED_REACTIONS = {"❤️", "😂", "😮", "😢", "🔥", "👍", "🙏", "😍"}
VOICE_CONTENT_TYPES = {"audio/mp4", "audio/m4a", "audio/x-m4a", "audio/aac", "audio/ogg", "audio/mpeg", "audio/webm"}
FILE_CONTENT_TYPES = {
    "application/pdf",
    "text/plain",
    "application/msword",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.ms-excel",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "application/zip",
}
MAX_VOICE_SECONDS = 300


def _events():
    from . import events  # local import avoids a cycle with serializers

    return events


# ---------------------------------------------------------------------------
# Conversations
# ---------------------------------------------------------------------------
def _initial_status(recipient, sender):
    """Active if the recipient follows the sender, otherwise a message request (never for teens).
    Someone the recipient restricted always lands in requests."""
    from apps.social_graph.selectors import has_restricted

    if is_following(recipient, sender) and not has_restricted(recipient, sender):
        return Membership.Status.ACTIVE
    from apps.accounts.age import is_teen

    if is_teen(recipient):
        raise PermissionDenied("This account only gets messages from people they follow.")
    prefs = getattr(recipient, "settings", None)
    if prefs is not None and not prefs.allow_message_requests:
        raise PermissionDenied("This account doesn't accept message requests.")
    return Membership.Status.REQUEST


@transaction.atomic
def start_direct(sender, recipient):
    if sender.pk == recipient.pk:
        raise ValidationError({"detail": "You can't message yourself."})
    if is_blocked_between(sender, recipient) or not recipient.is_active:
        raise NotFound("User not found.")
    key = ":".join(sorted([str(sender.pk), str(recipient.pk)]))
    conversation, created = Conversation.objects.get_or_create(
        direct_key=key, defaults={"kind": Conversation.Kind.DIRECT, "created_by": sender}
    )
    if created:
        Membership.objects.create(conversation=conversation, user=sender)
        Membership.objects.create(conversation=conversation, user=recipient, status=_initial_status(recipient, sender))
    else:
        # Re-open a chat the sender had left/declined; the recipient's state is kept.
        Membership.objects.filter(conversation=conversation, user=sender, status=Membership.Status.LEFT).update(
            status=Membership.Status.ACTIVE
        )
        Membership.objects.filter(conversation=conversation, user=sender, status=Membership.Status.REQUEST).update(
            status=Membership.Status.ACTIVE  # replying to a request accepts it
        )
    return conversation


def _system_message(conversation, actor, text):
    msg = Message.objects.create(conversation=conversation, sender=actor, kind=Message.Kind.SYSTEM, body=text)
    Conversation.objects.filter(pk=conversation.pk).update(last_message_at=msg.created_at)
    _events().group_changed(msg)
    return msg


def _check_can_add(actor, users):
    for user in users:
        if user.pk == actor.pk:
            continue
        if is_blocked_between(actor, user) or not user.is_active:
            raise ValidationError({"usernames": [f"You can't add @{user.username}."]})


def _resolve_usernames(usernames):
    names = {u.strip().lstrip("@").lower() for u in usernames if u.strip()}
    users = list(User.objects.filter(username__in=names, is_active=True))
    if len(users) != len(names):
        raise ValidationError({"usernames": ["One or more accounts were not found."]})
    return users


@transaction.atomic
def create_group(creator, title, usernames):
    members = [u for u in _resolve_usernames(usernames) if u.pk != creator.pk]
    if len(members) < 2:
        raise ValidationError({"usernames": ["A group needs at least 2 other people."]})
    if len(members) + 1 > MAX_GROUP_MEMBERS:
        raise ValidationError({"usernames": [f"Groups can have at most {MAX_GROUP_MEMBERS} members."]})
    _check_can_add(creator, members)
    conversation = Conversation.objects.create(kind=Conversation.Kind.GROUP, title=title.strip(), created_by=creator)
    Membership.objects.create(conversation=conversation, user=creator, role=Membership.Role.ADMIN)
    for user in members:
        Membership.objects.create(conversation=conversation, user=user, status=_initial_status(user, creator))
    _system_message(conversation, creator, f"@{creator.username} created the group")
    return conversation


def _require_admin(membership):
    if membership.conversation.kind != Conversation.Kind.GROUP:
        raise ValidationError({"detail": "Only group chats have members to manage."})
    if membership.role != Membership.Role.ADMIN or membership.status != Membership.Status.ACTIVE:
        raise PermissionDenied("Only group admins can do this.")


@transaction.atomic
def add_members(membership, usernames):
    _require_admin(membership)
    conversation, actor = membership.conversation, membership.user
    users = _resolve_usernames(usernames)
    _check_can_add(actor, users)
    current = Membership.objects.filter(conversation=conversation).exclude(status=Membership.Status.LEFT).count()
    if current + len(users) > MAX_GROUP_MEMBERS:
        raise ValidationError({"usernames": [f"Groups can have at most {MAX_GROUP_MEMBERS} members."]})
    for user in users:
        Membership.objects.update_or_create(
            conversation=conversation,
            user=user,
            defaults={
                "status": _initial_status(user, actor),
                "role": Membership.Role.MEMBER,
                "cleared_at": timezone.now(),
            },
        )
        _system_message(conversation, actor, f"@{actor.username} added @{user.username}")


@transaction.atomic
def remove_member(membership, username):
    _require_admin(membership)
    target = (
        Membership.objects.filter(conversation=membership.conversation, user__username__iexact=username)
        .exclude(status=Membership.Status.LEFT)
        .first()
    )
    if target is None:
        raise NotFound("Member not found.")
    if target.user_id == membership.user_id:
        raise ValidationError({"detail": "Use leave to exit the group."})
    target.status = Membership.Status.LEFT
    target.save(update_fields=["status", "updated_at"])
    _system_message(
        membership.conversation, membership.user, f"@{membership.user.username} removed @{target.user.username}"
    )


@transaction.atomic
def leave(membership):
    conversation = membership.conversation
    membership.status = Membership.Status.LEFT
    membership.role = Membership.Role.MEMBER
    if conversation.kind == Conversation.Kind.DIRECT:
        membership.cleared_at = timezone.now()  # "delete chat": history stays hidden if it re-opens
    membership.save(update_fields=["status", "role", "cleared_at", "updated_at"])
    if conversation.kind == Conversation.Kind.GROUP:
        _system_message(conversation, membership.user, f"@{membership.user.username} left")
        remaining = Membership.objects.filter(conversation=conversation, status=Membership.Status.ACTIVE)
        if remaining.exists() and not remaining.filter(role=Membership.Role.ADMIN).exists():
            heir = remaining.order_by("created_at").first()  # never leave a group without an admin
            heir.role = Membership.Role.ADMIN
            heir.save(update_fields=["role", "updated_at"])


def accept_request(membership):
    if membership.status != Membership.Status.REQUEST:
        raise ValidationError({"detail": "There's no pending request."})
    membership.status = Membership.Status.ACTIVE
    membership.save(update_fields=["status", "updated_at"])


def decline_request(membership):
    """Silently declines: the sender is not told."""
    if membership.status != Membership.Status.REQUEST:
        raise ValidationError({"detail": "There's no pending request."})
    membership.status = Membership.Status.LEFT
    membership.cleared_at = timezone.now()
    membership.save(update_fields=["status", "cleared_at", "updated_at"])


def set_muted(membership, muted):
    membership.is_muted = muted
    membership.save(update_fields=["is_muted", "updated_at"])


def clear_history(membership):
    """Hide all current messages for me only."""
    membership.cleared_at = timezone.now()
    membership.save(update_fields=["cleared_at", "updated_at"])


def rename_group(membership, title):
    _require_admin(membership)
    conversation = membership.conversation
    conversation.title = title.strip()
    conversation.save(update_fields=["title", "updated_at"])
    _system_message(conversation, membership.user, f"@{membership.user.username} renamed the group")


# ---------------------------------------------------------------------------
# Attachments
# ---------------------------------------------------------------------------
def upload_attachment(*, uploader, file, kind=None, duration_seconds=None):
    content_type = (getattr(file, "content_type", "") or "").split(";")[0].lower()
    name = file.name[:200]
    try:
        if kind == Attachment.Kind.VOICE:
            if content_type not in VOICE_CONTENT_TYPES:
                raise DjangoValidationError("Voice notes must be AAC/M4A, MP3, Ogg or WebM audio.")
            if file.size > 10 * 1024 * 1024:
                raise DjangoValidationError("Voice note is too large.")
            if duration_seconds is not None and not (0 < duration_seconds <= MAX_VOICE_SECONDS):
                raise DjangoValidationError(f"Voice notes can be at most {MAX_VOICE_SECONDS // 60} minutes.")
            stored, width, height = file, None, None
        elif content_type.startswith("image/"):
            validate_image_file(file)
            stored, width, height = strip_image_metadata(file)
            kind = Attachment.Kind.IMAGE
        elif content_type.startswith("video/"):
            validate_video_file(file)  # transcoded by the worker, which also drops its metadata
            stored, width, height, kind = file, None, None, Attachment.Kind.VIDEO
        elif content_type in FILE_CONTENT_TYPES:
            if file.size > settings.MAX_MESSAGE_FILE_BYTES:
                raise DjangoValidationError("File is too large.")
            stored, width, height, kind = file, None, None, Attachment.Kind.FILE
        else:
            raise DjangoValidationError("This file type can't be sent.")
    except DjangoValidationError as exc:
        raise ValidationError({"file": exc.messages}) from exc
    is_video = kind == Attachment.Kind.VIDEO
    attachment = Attachment.objects.create(
        uploader=uploader,
        file=stored,
        kind=kind,
        original_name=name,
        content_type=content_type,
        size=file.size,
        duration_seconds=duration_seconds if kind == Attachment.Kind.VOICE else None,
        width=width,
        height=height,
        processing_status="pending" if is_video else "ready",
    )
    if is_video:
        from .tasks import process_attachment_video

        aid = str(attachment.pk)
        transaction.on_commit(lambda: process_attachment_video.delay(aid))
    return attachment


# ---------------------------------------------------------------------------
# Messages
# ---------------------------------------------------------------------------
def _check_can_send(membership):
    conversation, sender = membership.conversation, membership.user
    if membership.status != Membership.Status.ACTIVE:
        raise PermissionDenied("Accept this message request to reply.")
    others = Membership.objects.filter(conversation=conversation).exclude(user=sender).select_related("user")
    if conversation.kind == Conversation.Kind.DIRECT:
        other = others.first()
        if other is None or is_blocked_between(sender, other.user) or not other.user.is_active:
            raise PermissionDenied("You can't message this account.")
        if other.status == Membership.Status.LEFT:
            # They declined or deleted the chat: a new message re-opens it for them
            # (active if they follow the sender, otherwise as a request). Old history stays hidden.
            other.status = _initial_status(other.user, sender)
            other.save(update_fields=["status", "updated_at"])
        if other.status == Membership.Status.REQUEST:
            pending = Message.objects.filter(conversation=conversation, sender=sender)
            if other.cleared_at:
                pending = pending.filter(created_at__gt=other.cleared_at)
            if pending.count() >= REQUEST_MESSAGE_LIMIT:
                raise PermissionDenied("Wait until they accept your message request.")
    else:
        blocked = [m.user for m in others if m.status != Membership.Status.LEFT and is_blocked_between(sender, m.user)]
        if blocked:
            raise PermissionDenied("You can't message this group.")


@transaction.atomic
def send_message(
    *, membership, body="", attachment_id=None, reply_to_id=None, shared_post_id=None, client_id="", story=None
):
    """`story` is set only by stories.services.reply, which has already checked the sender can see it."""
    sender, conversation = membership.user, membership.conversation
    if client_id:
        existing = Message.objects.filter(sender=sender, client_id=client_id).first()
        if existing:  # retried request: return the original, never a duplicate
            if existing.conversation_id != conversation.pk:
                raise ValidationError({"client_id": ["This client_id was used in another conversation."]})
            return existing, False
    _check_can_send(membership)
    from apps.antispam.checks import screen

    screen(sender, body, "message")

    body = (body or "").strip()
    attachment = shared_post = reply_to = None
    if attachment_id:
        attachment = Attachment.objects.filter(pk=attachment_id, uploader=sender, message__isnull=True).first()
        if attachment is None:
            raise ValidationError({"attachment_id": ["Attachment not found or already sent."]})
    if shared_post_id:
        shared_post = get_visible_post_or_none(sender, shared_post_id)
        if shared_post is None:
            raise ValidationError({"shared_post_id": ["Post not found."]})
    if reply_to_id:
        reply_to = Message.objects.filter(pk=reply_to_id, conversation=conversation).first()
        if reply_to is None:
            raise ValidationError({"reply_to_id": ["Message not found."]})
    if not (body or attachment or shared_post):
        raise ValidationError({"detail": "Message is empty."})

    if story is not None and not body:
        raise ValidationError({"body": ["Write a reply."]})
    kind = Message.Kind.TEXT
    if attachment:
        kind = Message.Kind.ATTACHMENT
    elif shared_post:
        kind = Message.Kind.POST_SHARE
    elif story is not None:
        kind = Message.Kind.STORY_REPLY
    try:
        with transaction.atomic():
            message = Message.objects.create(
                conversation=conversation,
                sender=sender,
                kind=kind,
                body=body,
                attachment=attachment,
                shared_post=shared_post,
                story=story,
                reply_to=reply_to,
                client_id=client_id or "",
            )
    except IntegrityError:  # concurrent retry with the same client_id
        return Message.objects.get(sender=sender, client_id=client_id), False
    Conversation.objects.filter(pk=conversation.pk).update(last_message_at=message.created_at)
    membership.last_read_at = message.created_at
    membership.save(update_fields=["last_read_at", "updated_at"])
    if shared_post is not None:
        from apps.insights.models import PostShare
        from apps.insights.services import record_share

        record_share(sender, shared_post, PostShare.Channel.MESSAGE)
    _events().message_created(message)
    return message, True


def mark_read(membership):
    membership.last_read_at = timezone.now()
    membership.save(update_fields=["last_read_at", "updated_at"])
    _events().conversation_read(membership)


def react(message, user, emoji):
    if emoji not in ALLOWED_REACTIONS:
        raise ValidationError({"emoji": ["Unsupported reaction."]})
    if message.is_unsent or message.kind == Message.Kind.SYSTEM:
        raise ValidationError({"detail": "You can't react to this message."})
    reaction, _ = MessageReaction.objects.update_or_create(message=message, user=user, defaults={"emoji": emoji})
    _events().reactions_changed(message)
    return reaction


def unreact(message, user):
    if MessageReaction.objects.filter(message=message, user=user).delete()[0]:
        _events().reactions_changed(message)


@transaction.atomic
def unsend(message, user):
    if message.sender_id != user.pk:
        raise PermissionDenied("You can only unsend your own messages.")
    if message.is_unsent:
        return
    if timezone.now() - message.created_at > UNSEND_WINDOW:
        raise PermissionDenied("Messages can only be unsent within 15 minutes.")
    _wipe(message)


@transaction.atomic
def remove_by_moderators(message):
    """VYRA moderators remove a reported message: same effect as unsending, at any age."""
    if not message.is_unsent:
        _wipe(message)


def _wipe(message):
    attachment = message.attachment
    message.body = ""
    message.is_unsent = True
    message.attachment = None
    message.shared_post = None
    message.story = None
    message.save(update_fields=["body", "is_unsent", "attachment", "shared_post", "story", "updated_at"])
    MessageReaction.objects.filter(message=message).delete()
    from .signals import drop_translations

    drop_translations([message.pk])
    if attachment:
        attachment.delete()  # signal removes the file
    _events().message_unsent(message)


def hide_for_me(message, user):
    MessageHide.objects.get_or_create(message=message, user=user)
