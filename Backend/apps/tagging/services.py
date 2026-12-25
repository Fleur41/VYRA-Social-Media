"""
@mentions in captions and comments, and people tagged in posts.

The person being mentioned or tagged is in control:
- allow_mentions_from / allow_tags_from (everyone, people they follow, no one);
- blocks either way always win;
- they must be able to see the post, so a mention never leaks a private post;
- review_tags holds tags for their approval; removing yourself is final for that post.
A mention that isn't allowed simply stays plain text: the author isn't told why.
"""

import re

from django.db import transaction
from rest_framework.exceptions import ValidationError

from apps.accounts.models import User, UserSettings
from apps.notifications.models import Notification
from apps.notifications.services import notify
from apps.posts.models import Post, PostMedia

from .models import Mention, PostTag

MENTION_RE = re.compile(r"(?<![\w@.])@([A-Za-z0-9._]{3,30})")
MAX_MENTIONS = 20
MAX_TAGS = 20
Audience = UserSettings.Audience


def extract_mentions(text):
    """Lowercase usernames in order, de-duplicated; a sentence-ending '.' isn't part of the name."""
    names = []
    for raw in MENTION_RE.findall(text or ""):
        name = raw.rstrip(".").lower()
        if len(name) >= 3 and name not in names:
            names.append(name)
    return names[:MAX_MENTIONS]


def _allows(target, actor, field):
    """Does `target` accept a mention/tag from `actor` (setting + blocks)? Self is always fine."""
    from apps.social_graph.selectors import is_blocked_between, is_following

    if target.pk == actor.pk:
        return True
    if not target.is_active or is_blocked_between(target, actor):
        return False
    from apps.social_graph.selectors import has_restricted

    if has_restricted(target, actor):
        return False
    audience = getattr(getattr(target, "settings", None), field, Audience.EVERYONE)
    if audience == Audience.NOBODY:
        return False
    if audience == Audience.FOLLOWING:
        return is_following(target, actor)
    return True


def _can_see(user, post, *, processing=False):
    from apps.posts.selectors import visible_posts_for

    return user.pk == post.author_id or visible_posts_for(user, processing=processing).filter(pk=post.pk).exists()


def can_mention(actor, target, post, *, processing=False):
    return _allows(target, actor, "allow_mentions_from") and _can_see(target, post, processing=processing)


def _waits_for_video(post):
    """
    Nobody else can open a post until its videos are processed, so `announce` tells people then.
    The lock makes the worker wait for this transaction, so it can't finish without seeing them.
    """
    ready = PostMedia.ProcessingStatus.READY
    return bool(post.media.select_for_update().exclude(processing_status=ready).values_list("pk", flat=True))


@transaction.atomic
def announce(post):
    """The post's videos are ready: tell the people mentioned and tagged who haven't been told."""
    post = Post.objects.select_for_update().get(pk=post.pk)  # two videos may finish at once
    if _waits_for_video(post):
        return
    V = Notification.Verb
    tags = PostTag.objects.filter(post=post).exclude(status=PostTag.Status.REMOVED).select_related("user")
    people = [(m.user, V.MENTION) for m in Mention.objects.filter(post=post).select_related("user")]
    people += [(t.user, V.TAG_REQUEST if t.status == PostTag.Status.PENDING else V.TAG) for t in tags]
    for user, verb in people:
        told = Notification.objects.filter(recipient=user, post=post, verb=verb).exists()
        if not told and _can_see(user, post):
            notify(recipient=user, actor=post.author, verb=verb, post=post)


def _resolve(names):
    found = User.objects.filter(username__in=names, is_active=True).select_related("settings")
    by_name = {u.username: u for u in found}
    return [by_name[n] for n in names if n in by_name]


@transaction.atomic
def sync_mentions(*, author, text, post=None, comment=None):
    """
    Bring Mention rows for one caption/comment in line with its text. Only people newly
    mentioned are notified, so editing a caption doesn't re-notify; removed mentions
    withdraw their notification.
    """
    target_post = post or comment.post
    scope = {"post": post} if post is not None else {"comment": comment}
    wanted = {
        u.pk: u
        for u in _resolve(extract_mentions(text))
        if can_mention(author, u, target_post, processing=post is not None)
    }
    waits = post is not None and _waits_for_video(post)
    existing = set(Mention.objects.filter(**scope).values_list("user_id", flat=True))
    gone = existing - set(wanted)
    if gone:
        Mention.objects.filter(**scope, user_id__in=gone).delete()
        verb = Notification.Verb.MENTION if post is not None else Notification.Verb.COMMENT_MENTION
        Notification.objects.filter(verb=verb, actor=author, recipient_id__in=gone, **scope).delete()
    for user_id, user in wanted.items():
        if user_id in existing:
            continue
        Mention.objects.create(user=user, author=author, **scope)
        if post is not None:
            if not waits:
                notify(recipient=user, actor=author, verb=Notification.Verb.MENTION, post=post)
        else:
            notify(
                recipient=user, actor=author, verb=Notification.Verb.COMMENT_MENTION, post=target_post, comment=comment
            )


# --- tags -------------------------------------------------------------------------------
def _tag_error(username):
    # One message for every reason (not found, blocked, setting, can't see the post, removed
    # themselves) so tagging can't be used to probe someone's settings or blocks.
    return ValidationError({"tags": [f"You can't tag @{username}."]})


@transaction.atomic
def set_tags(post, actor, items):
    """
    Replace the post's tags with `items` ([{username, media_id?, x?, y?}]). Only the post's
    author may tag. New tags notify (or ask for approval); dropped tags are deleted along
    with their notifications. Tags people removed themselves from stay removed.
    """
    if post.author_id != actor.pk:
        raise ValidationError({"detail": "Only the author can tag people in a post."})
    if len(items) > MAX_TAGS:
        raise ValidationError({"tags": [f"You can tag up to {MAX_TAGS} people."]})
    media_ids = {m.pk for m in post.media.all()}
    names = [i["username"].lstrip("@").lower() for i in items]
    if len(set(names)) != len(names):
        raise ValidationError({"tags": ["Each person can be tagged once."]})
    users = {u.username: u for u in _resolve(names)}
    current = {t.user_id: t for t in PostTag.objects.filter(post=post)}
    keep = set()
    waits = _waits_for_video(post)
    for item, name in zip(items, names, strict=True):
        user = users.get(name)
        if user is None or user.pk == actor.pk:
            raise _tag_error(name)
        media_id = item.get("media_id")
        if media_id is not None and media_id not in media_ids:
            raise ValidationError({"tags": [f"That photo isn't part of this post (@{name})."]})
        x, y = item.get("x"), item.get("y")
        if (x is None) != (y is None):
            raise ValidationError({"tags": ["Give both x and y, or neither."]})
        position = {"media_id": media_id, "x": x, "y": y}
        tag = current.get(user.pk)
        if tag is not None:
            if tag.status == PostTag.Status.REMOVED:
                raise _tag_error(name)
            keep.add(user.pk)
            if (tag.media_id, tag.x, tag.y) != (media_id, x, y):
                PostTag.objects.filter(pk=tag.pk).update(**position)
            continue
        if not (_allows(user, actor, "allow_tags_from") and _can_see(user, post, processing=True)):
            raise _tag_error(name)
        review = getattr(getattr(user, "settings", None), "review_tags", False)
        status = PostTag.Status.PENDING if review else PostTag.Status.APPROVED
        PostTag.objects.create(post=post, user=user, tagged_by=actor, status=status, **position)
        keep.add(user.pk)
        if not waits:
            verb = Notification.Verb.TAG_REQUEST if review else Notification.Verb.TAG
            notify(recipient=user, actor=actor, verb=verb, post=post)
    dropped = [uid for uid, t in current.items() if uid not in keep and t.status != PostTag.Status.REMOVED]
    if dropped:
        PostTag.objects.filter(post=post, user_id__in=dropped).delete()
        Notification.objects.filter(
            post=post, recipient_id__in=dropped, verb__in=[Notification.Verb.TAG, Notification.Verb.TAG_REQUEST]
        ).delete()


def drop_tags_on(post, media):
    """These photos are leaving the post, and the people tagged on them with them. Tags of the whole post stay."""
    tags = PostTag.objects.filter(post=post, media__in=media)
    people = list(tags.values_list("user_id", flat=True))
    tags.delete()
    Notification.objects.filter(
        post=post, recipient_id__in=people, verb__in=[Notification.Verb.TAG, Notification.Verb.TAG_REQUEST]
    ).delete()


@transaction.atomic
def approve_tag(tag):
    if tag.status != PostTag.Status.PENDING:
        raise ValidationError({"detail": "There's no tag waiting for your approval."})
    tag.status = PostTag.Status.APPROVED
    tag.save(update_fields=["status", "updated_at"])
    Notification.objects.filter(post=tag.post, recipient=tag.user, verb=Notification.Verb.TAG_REQUEST).update(
        verb=Notification.Verb.TAG, is_read=True
    )
    return tag


@transaction.atomic
def remove_self(tag):
    """The tagged person removes themselves; the author can't tag them on this post again."""
    tag.status = PostTag.Status.REMOVED
    tag.media, tag.x, tag.y = None, None, None
    tag.save(update_fields=["status", "media", "x", "y", "updated_at"])
    Notification.objects.filter(
        post=tag.post, recipient=tag.user, verb__in=[Notification.Verb.TAG, Notification.Verb.TAG_REQUEST]
    ).delete()
