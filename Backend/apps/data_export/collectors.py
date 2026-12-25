"""
What goes into an export: everything the person created or that describes
their account, and nothing that is only someone else's. Conversations include
the person's own messages and attachments, not what other members wrote.
Internal moderation notes and who reported them are never included.
Each collector returns (json_rows, [(archive_path, FieldFile), ...]).
"""


def _rows(qs, *fields):
    return list(qs.values(*fields))


def _files(prefix, items):
    """[(archive path, FieldFile)] for objects with a file, keeping the original extension."""
    out = []
    for key, field_file in items:
        if field_file:
            ext = field_file.name.rsplit(".", 1)[-1] if "." in field_file.name else "bin"
            out.append((f"{prefix}/{key}.{ext}", field_file))
    return out


def account(user):
    from apps.accounts.models import EmailChange, SecurityEvent, UserSettings
    from apps.notifications.models import Device
    from apps.social_login.models import SocialIdentity

    profile = {
        "id": user.pk,
        "username": user.username,
        "email": user.email,
        "display_name": user.display_name,
        "bio": user.bio,
        "website": user.website,
        "location": user.location,
        "is_private": user.is_private,
        "is_verified": user.is_verified,
        "email_verified": user.email_verified,
        "date_joined": user.date_joined,
        "last_login": user.last_login,
    }
    settings_row = UserSettings.objects.filter(user=user).values().first() or {}
    settings_row.pop("id", None)
    settings_row.pop("user_id", None)
    data = {
        "profile": profile,
        "settings": settings_row,
        "pending_email_change": _rows(EmailChange.objects.filter(user=user), "email", "requested_at"),
        "security_events": _rows(
            SecurityEvent.objects.filter(user=user).order_by("created_at"),
            "event_type",
            "device_name",
            "ip_address",
            "user_agent",
            "created_at",
        ),
        # Push tokens are credentials for the device, so they're left out.
        "devices": _rows(
            Device.objects.filter(user=user), "platform", "app_version", "locale", "created_at", "last_seen_at"
        ),
        # The provider's account id is an identifier for sign-in only; the provider and email are enough.
        "linked_sign_in_accounts": _rows(
            SocialIdentity.objects.filter(user=user), "provider", "email", "created_at", "last_used_at"
        ),
    }
    return data, _files("profile", [("avatar", user.avatar)])


def social(user):
    from apps.social_graph.models import Block, CloseFriend, Follow, Mute

    return {
        "following": _rows(Follow.objects.filter(follower=user), "following__username", "status", "created_at"),
        "followers": _rows(Follow.objects.filter(following=user), "follower__username", "status", "created_at"),
        "blocked": _rows(Block.objects.filter(blocker=user), "blocked__username", "created_at"),
        "muted": _rows(Mute.objects.filter(muter=user), "muted__username", "created_at"),
        "close_friends": _rows(CloseFriend.objects.filter(owner=user), "friend__username", "created_at"),
    }, []


def posts(user):
    from apps.activity.models import DailyUsage
    from apps.insights.models import PostShare, PostView
    from apps.interactions.models import Bookmark, Comment, CommentLike, Like
    from apps.posts.models import Post, PostMedia
    from apps.tagging.models import Mention, PostTag

    own = Post.objects.filter(author=user).prefetch_related("hashtags").order_by("created_at")
    post_rows = []
    for p in own:
        post_rows.append(
            {
                "id": p.pk,
                "kind": p.kind,
                "caption": p.caption,
                "visibility": p.visibility,
                "location_name": p.location_name,
                "hashtags": [h.name for h in p.hashtags.all()],
                "repost_of": p.repost_of_id,
                "is_archived": p.is_archived,
                "removed_by_moderators": p.removed_at is not None,
                "comments_enabled": p.comments_enabled,
                "allow_downloads": p.allow_downloads,
                "created_at": p.created_at,
                "edited_at": p.edited_at,
            }
        )
    media = PostMedia.objects.filter(owner=user, post__isnull=False)
    data = {
        "posts": post_rows,
        "media": _rows(media, "id", "post_id", "media_type", "alt_text", "position", "created_at"),
        "comments": _rows(
            Comment.objects.filter(author=user).order_by("created_at"),
            "id",
            "post_id",
            "parent_id",
            "body",
            "created_at",
        ),
        "likes": _rows(Like.objects.filter(user=user), "post_id", "created_at"),
        "comment_likes": _rows(CommentLike.objects.filter(user=user), "comment_id", "created_at"),
        "saved": _rows(Bookmark.objects.filter(user=user), "post_id", "created_at"),
        # Tags you added to your posts, and the posts you're tagged in (ids only: those posts are others').
        "tags_added": _rows(
            PostTag.objects.filter(tagged_by=user), "post_id", "user__username", "status", "created_at"
        ),
        "tagged_in": _rows(PostTag.objects.filter(user=user), "post_id", "status", "created_at"),
        "mentioned_in": _rows(Mention.objects.filter(user=user), "post_id", "comment_id", "created_at"),
        # Views are kept for VIEW_RETENTION_DAYS, so this covers that window.
        "posts_you_viewed": _rows(
            PostView.objects.filter(viewer=user), "post_id", "source", "created_at", "last_viewed_at"
        ),
        "posts_you_shared": _rows(PostShare.objects.filter(user=user), "post_id", "channel", "created_at"),
        "time_spent_per_day": _rows(DailyUsage.objects.filter(user=user), "date", "seconds"),
    }
    return data, _files("posts", [(f"{m.post_id}/{m.position}-{m.pk}", m.file) for m in media])


def stories_and_audio(user):
    from apps.highlights.models import Highlight
    from apps.reels.models import Audio
    from apps.stories.models import Story

    stories = Story.objects.filter(author=user)  # active, archived or kept by a highlight
    highlights = Highlight.objects.filter(owner=user).prefetch_related("items")
    audio = Audio.objects.filter(creator=user)
    data = {
        "stories": _rows(stories, "id", "media_type", "caption", "alt_text", "audience", "created_at", "expires_at"),
        "highlights": [
            {"id": h.pk, "title": h.title, "story_ids": [i.story_id for i in h.items.all()], "created_at": h.created_at}
            for h in highlights
        ],
        "original_audio": _rows(audio, "id", "title", "allow_reuse", "allow_download", "created_at"),
    }
    files = _files("stories", [(s.pk, s.media) for s in stories]) + _files("audio", [(a.pk, a.file) for a in audio])
    return data, files


def messages(user):
    from apps.calls.models import CallSession
    from apps.messaging.models import Membership, Message

    memberships = Membership.objects.filter(user=user).select_related("conversation")
    conversations = []
    for m in memberships:
        conv = m.conversation
        conversations.append(
            {
                "id": conv.pk,
                "kind": conv.kind,
                "title": conv.title,
                "members": list(conv.memberships.values_list("user__username", flat=True)),
                "joined_at": m.created_at,
            }
        )
    mine = Message.objects.filter(sender=user, is_unsent=False).select_related("attachment").order_by("created_at")
    data = {
        "conversations": conversations,
        "messages_you_sent": [
            {
                "conversation_id": msg.conversation_id,
                "kind": msg.kind,
                "body": msg.body,
                "attachment": msg.attachment.original_name if msg.attachment_id else None,
                "created_at": msg.created_at,
            }
            for msg in mine
        ],
        "calls": _rows(
            CallSession.objects.filter(participants__user=user).order_by("created_at"),
            "id",
            "conversation_id",
            "kind",
            "status",
            "initiator__username",
            "created_at",
            "answered_at",
            "ended_at",
        ),
    }
    files = _files("attachments", [(msg.attachment_id, msg.attachment.file) for msg in mine if msg.attachment_id])
    return data, files


def auri_and_missions(user):
    from apps.auri.models import AuriAction, AuriMessage, AuriSession
    from apps.missions.models import MissionEnrollment, PointsEntry, StepProgress

    return {
        "auri_conversations": _rows(AuriSession.objects.filter(user=user), "id", "title", "created_at"),
        "auri_messages": _rows(
            AuriMessage.objects.filter(session__user=user).order_by("created_at"),
            "session_id",
            "role",
            "content",
            "status",
            "feedback",
            "created_at",
        ),
        "auri_drafts": _rows(AuriAction.objects.filter(user=user), "kind", "payload", "status", "result", "created_at"),
        "missions": _rows(
            MissionEnrollment.objects.filter(user=user),
            "id",
            "template__slug",
            "status",
            "created_at",
            "due_at",
            "completed_at",
            "reminders_enabled",
        ),
        "mission_steps": _rows(
            StepProgress.objects.filter(enrollment__user=user), "enrollment_id", "step__title", "count", "completed_at"
        ),
        "points": _rows(PointsEntry.objects.filter(user=user), "reason", "template__slug", "points", "created_at"),
    }, []


def communities_opportunities_live(user):
    from apps.communities.models import CommunityComment, CommunityPost, Membership
    from apps.live.models import LiveComment, LiveReminder, LiveSession
    from apps.opportunities.models import Opportunity, OpportunityResponse, SavedOpportunity

    return {
        "community_memberships": _rows(
            Membership.objects.filter(user=user), "community__slug", "role", "status", "created_at"
        ),
        "community_posts": _rows(
            CommunityPost.objects.filter(author=user), "id", "community__slug", "body", "link_url", "created_at"
        ),
        "community_comments": _rows(
            CommunityComment.objects.filter(author=user), "id", "post_id", "body", "created_at"
        ),
        "opportunities_posted": _rows(
            Opportunity.objects.filter(organizer=user),
            "id",
            "kind",
            "title",
            "description",
            "status",
            "starts_at",
            "created_at",
        ),
        "opportunities_saved": _rows(
            SavedOpportunity.objects.filter(user=user), "opportunity_id", "remind", "created_at"
        ),
        "opportunity_responses": _rows(
            OpportunityResponse.objects.filter(user=user), "opportunity_id", "message", "status", "created_at"
        ),
        "lives_hosted": _rows(
            LiveSession.objects.filter(host=user), "id", "title", "audience", "status", "started_at", "ended_at"
        ),
        "live_reminders": _rows(LiveReminder.objects.filter(user=user), "session_id", "created_at"),
        "live_chat": _rows(LiveComment.objects.filter(author=user), "session_id", "body", "created_at"),
    }, []


def activity_and_safety(user):
    from apps.accounts.models import LoginSession
    from apps.downloads.models import DownloadEvent
    from apps.legal.models import Acceptance
    from apps.moderation.models import ModerationAction, Report
    from apps.support.models import ProblemReport
    from apps.translation.models import TranslationFeedback

    return {
        "reports_you_made": _rows(
            Report.objects.filter(reporter=user),
            "target_type",
            "target_id",
            "reason",
            "details",
            "status",
            "created_at",
        ),
        # Decisions about you, as shown in the app: no internal notes, never who reported.
        "moderation_decisions": _rows(
            ModerationAction.objects.filter(target_user=user),
            "kind",
            "reason",
            "note",
            "target_type",
            "target_id",
            "created_at",
            "expires_at",
            "reversed_at",
            "appeal__status",
            "appeal__message",
        ),
        "downloads": _rows(DownloadEvent.objects.filter(user=user), "kind", "post_id", "audio_id", "created_at"),
        "translation_feedback": _rows(TranslationFeedback.objects.filter(user=user), "rating", "comment", "created_at"),
        "signed_in_devices": _rows(
            LoginSession.objects.filter(user=user),
            "device_name",
            "platform",
            "app_version",
            "ip_address",
            "created_at",
            "last_seen_at",
            "revoked_at",
        ),
        "legal_acceptances": _rows(
            Acceptance.objects.filter(user=user), "document__kind", "document__version", "accepted_at"
        ),
        "problem_reports": _rows(
            ProblemReport.objects.filter(user=user),
            "category",
            "description",
            "app_version",
            "device_model",
            "os_version",
            "status",
            "reply",
            "created_at",
        ),
    }, _files("problem_reports", [(f"{r.pk}", r.screenshot) for r in ProblemReport.objects.filter(user=user)])


SECTIONS = {
    "account": account,
    "social": social,
    "posts": posts,
    "stories_and_audio": stories_and_audio,
    "messages": messages,
    "auri_and_missions": auri_and_missions,
    "communities_opportunities_live": communities_opportunities_live,
    "activity_and_safety": activity_and_safety,
}
