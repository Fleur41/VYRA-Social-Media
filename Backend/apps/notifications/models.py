from django.conf import settings
from django.db import models

from common.models import TimeStampedModel


class Notification(TimeStampedModel):
    """In-app notification. Also delivered as a push (see push/) when the user has a device."""

    class Verb(models.TextChoices):
        FOLLOW = "follow", "started following you"
        FOLLOW_REQUEST = "follow_request", "requested to follow you"
        FOLLOW_ACCEPTED = "follow_accepted", "accepted your follow request"
        LIKE = "like", "liked your post"
        COMMENT = "comment", "commented on your post"
        REPLY = "reply", "replied to your comment"
        COMMENT_LIKE = "comment_like", "liked your comment"
        REPOST = "repost", "reposted your post"
        MENTION = "mention", "mentioned you in a post"
        COMMENT_MENTION = "comment_mention", "mentioned you in a comment"
        TAG = "tag", "tagged you in a post"
        TAG_REQUEST = "tag_request", "wants to tag you in a post"
        STORY_REACTION = "story_reaction", "reacted to your story"
        COMMUNITY_JOIN_REQUEST = "community_join_request", "asked to join your community"
        COMMUNITY_JOIN_APPROVED = "community_join_approved", "Your request to join was approved"
        COMMUNITY_COMMENT = "community_comment", "commented on your community post"
        LIVE_STARTED = "live_started", "is live now"
        OPPORTUNITY_RESPONSE = "opportunity_response", "is interested in your listing"
        MISSION_COMPLETED = "mission_completed", "You completed a mission"

    recipient = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="notifications")
    # Empty for VYRA's own notifications (mission completed, join approved).
    actor = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.CASCADE, related_name="+"
    )
    verb = models.CharField(max_length=30, choices=Verb.choices)
    post = models.ForeignKey("posts.Post", null=True, blank=True, on_delete=models.CASCADE, related_name="+")
    comment = models.ForeignKey(
        "interactions.Comment", null=True, blank=True, on_delete=models.CASCADE, related_name="+"
    )
    # What the notification is about; deleting it deletes the notification.
    story = models.ForeignKey("stories.Story", null=True, blank=True, on_delete=models.CASCADE, related_name="+")
    community = models.ForeignKey(
        "communities.Community", null=True, blank=True, on_delete=models.CASCADE, related_name="+"
    )
    community_post = models.ForeignKey(
        "communities.CommunityPost", null=True, blank=True, on_delete=models.CASCADE, related_name="+"
    )
    live_session = models.ForeignKey(
        "live.LiveSession", null=True, blank=True, on_delete=models.CASCADE, related_name="+"
    )
    opportunity = models.ForeignKey(
        "opportunities.Opportunity", null=True, blank=True, on_delete=models.CASCADE, related_name="+"
    )
    mission_enrollment = models.ForeignKey(
        "missions.MissionEnrollment", null=True, blank=True, on_delete=models.CASCADE, related_name="+"
    )
    is_read = models.BooleanField(default=False)

    class Meta:
        indexes = [
            models.Index(fields=["recipient", "-created_at"]),
            models.Index(fields=["recipient", "is_read"]),
        ]


class Device(TimeStampedModel):
    """A phone that can receive push notifications (FCM registration token)."""

    class Platform(models.TextChoices):
        ANDROID = "android", "Android"
        IOS = "ios", "iOS"
        WEB = "web", "Web"

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="devices")
    # The sign-in session that registered it: signing that device out removes it.
    session = models.ForeignKey(
        "accounts.LoginSession", null=True, blank=True, on_delete=models.SET_NULL, related_name="push_devices"
    )
    token = models.CharField(max_length=512, unique=True)
    platform = models.CharField(max_length=10, choices=Platform.choices, default=Platform.ANDROID)
    app_version = models.CharField(max_length=40, blank=True)
    locale = models.CharField(max_length=16, blank=True)  # for localized push text later
    last_seen_at = models.DateTimeField(auto_now=True)
