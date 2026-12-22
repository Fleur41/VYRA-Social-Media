package com.vyra.core.data

import com.vyra.core.network.NotificationDto
import java.time.Instant

/** [verb] is what the server calls it, in the list and in pushes. */
enum class NotificationKind(val verb: String) {
    /** The first two only come as a push: the app shows them in Chat. */
    MESSAGE("message"),
    MESSAGE_REQUEST("message_request"),
    FOLLOW("follow"),
    FOLLOW_REQUEST("follow_request"),
    FOLLOW_ACCEPTED("follow_accepted"),
    LIKE("like"),
    COMMENT("comment"),
    REPLY("reply"),
    COMMENT_LIKE("comment_like"),
    REPOST("repost"),
    MENTION("mention"),
    COMMENT_MENTION("comment_mention"),
    TAG("tag"),
    TAG_REQUEST("tag_request"),
    STORY_REACTION("story_reaction"),
    COMMUNITY_JOIN_REQUEST("community_join_request"),
    COMMUNITY_JOIN_APPROVED("community_join_approved"),
    COMMUNITY_COMMENT("community_comment"),
    LIVE_STARTED("live_started"),
    OPPORTUNITY_RESPONSE("opportunity_response"),
    MISSION_COMPLETED("mission_completed"),
    ;

    companion object {
        fun of(verb: String?) = entries.find { it.verb == verb }
    }
}

/** A screen that a notification, or a draft AURI prepared, opens. */
sealed interface Destination {
    data class Chat(val id: String) : Destination
    /** With [comments], for a comment notification, the post opens with its comments showing. */
    data class Post(val id: String, val comments: Boolean = false) : Destination
    data class Person(val username: String) : Destination
    data object FollowRequests : Destination

    /** Tags waiting for the person's approval. */
    data object TagReview : Destination
    data object Notifications : Destination
    data class Mission(val enrollmentId: String) : Destination
    data object Missions : Destination
    data class Community(val slug: String) : Destination
    data class CommunityPost(val id: String) : Destination

    /** A private community's requests to join, for its moderators. */
    data class JoinRequests(val slug: String) : Destination

    /** A listing; its organizer also sees who is interested there. */
    data class Opportunity(val id: String) : Destination

    /** A live; once it has ended, the screen says so. */
    data class Live(val id: String) : Destination

    /** "Download your data", once a copy is ready. */
    data object DataExport : Destination

    /** What VYRA's moderators decided about this person. */
    data object AccountStatus : Destination

    /** A call ringing for this person; with [answer], answered at once. */
    data class Call(val id: String, val answer: Boolean = false) : Destination

    companion object {
        /** `null` if the app has no screen for it yet. */
        fun of(
            kind: NotificationKind?,
            actor: String?,
            postId: String?,
            chatId: String? = null,
            community: String? = null,
            communityPostId: String? = null,
            opportunityId: String? = null,
            liveId: String? = null,
        ): Destination? = when (kind) {
            NotificationKind.MESSAGE, NotificationKind.MESSAGE_REQUEST -> chatId?.let(::Chat)
            NotificationKind.FOLLOW_REQUEST -> FollowRequests
            NotificationKind.TAG_REQUEST -> TagReview
            NotificationKind.MISSION_COMPLETED -> Missions
            NotificationKind.COMMUNITY_JOIN_REQUEST -> community?.let(::JoinRequests)
            NotificationKind.COMMUNITY_JOIN_APPROVED -> community?.let(::Community)
            NotificationKind.COMMUNITY_COMMENT -> communityPostId?.let(::CommunityPost) ?: community?.let(::Community)
            NotificationKind.OPPORTUNITY_RESPONSE -> opportunityId?.let(::Opportunity)
            NotificationKind.LIVE_STARTED -> liveId?.let(::Live) ?: actor?.let(::Person)
            NotificationKind.FOLLOW, NotificationKind.FOLLOW_ACCEPTED, NotificationKind.STORY_REACTION,
            -> actor?.let(::Person)
            NotificationKind.COMMENT, NotificationKind.REPLY, NotificationKind.COMMENT_LIKE, NotificationKind.COMMENT_MENTION,
            -> postId?.let { Post(it, comments = true) }
            else -> postId?.let { Post(it) }
        }
    }
}

data class AppNotification(
    val id: String,
    /** `null` for kinds added to the server after this version of the app: [fallback] says what it is. */
    val kind: NotificationKind?,
    val fallback: String,
    val actor: User?,
    val community: String,
    val mission: String,
    val destination: Destination?,
    val isRead: Boolean,
    val createdAt: Instant,
    val postId: String? = null,
    val commentId: String? = null,
    val thumbnailUrl: String? = null,
    /** For a Follow back button: set on follows only. */
    val followStatus: FollowStatus? = null,
)

internal fun NotificationDto.toNotification(): AppNotification {
    val kind = NotificationKind.of(verb)
    return AppNotification(
        id = id,
        kind = kind,
        fallback = message,
        actor = actor?.toUser(),
        community = communityName.orEmpty(),
        mission = missionTitle.orEmpty(),
        destination = Destination.of(
            kind,
            actor?.username,
            postId,
            community = communitySlug,
            communityPostId = communityPostId,
            opportunityId = opportunityId,
            liveId = liveSessionId,
        ),
        isRead = isRead,
        createdAt = instant(createdAt),
        postId = postId,
        commentId = commentId,
        thumbnailUrl = postThumbnailUrl,
        followStatus = followState?.let(FollowStatus::of),
    )
}
