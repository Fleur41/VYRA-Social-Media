package com.vyra.core.data

import androidx.annotation.Keep
import java.time.Instant

data class User(
    val id: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String?,
    val isVerified: Boolean,
) {
    val name get() = displayName.ifBlank { username }
}

/** The server prepares every video first. Until it's ready, only its author sees it. */
enum class VideoStatus {
    PREPARING,
    READY,
    FAILED;

    internal companion object {
        fun of(value: String) = when (value) {
            "pending" -> PREPARING
            "failed" -> FAILED
            else -> READY
        }
    }
}

data class Media(
    val id: String,
    /** What to show: the photo, or a still of a video. */
    val imageUrl: String?,
    val isVideo: Boolean,
    /** Only while [videoStatus] is [VideoStatus.READY]. */
    val videoUrl: String?,
    val videoStatus: VideoStatus,
    /** Why the video failed, from the server. */
    val videoError: String,
    val altText: String,
    val aspectRatio: Float,
)

/** Someone tagged in a post, at a point (0–1) on the photo [mediaId] if one was chosen. */
data class PostTag(
    val user: User,
    val mediaId: String?,
    val x: Float?,
    val y: Float?,
    /** Waiting for the person to approve it; only the post's author and that person know. */
    val isPending: Boolean = false,
)

/** Where someone came across a post; its author sees how many came from each. */
enum class ViewSource(internal val api: String) {
    FEED("feed"),
    REELS("reels"),
    EXPLORE("explore"),
    PROFILE("profile"),
    SEARCH("search"),
    HASHTAG("hashtag"),

    /** Someone sent it to them. */
    SHARED("shared"),
    OTHER("other"),
}

data class OriginalPost(val id: String, val author: User, val caption: String, val media: List<Media>)

data class Post(
    val id: String,
    val isReel: Boolean = false,
    val author: User,
    val caption: String,
    val mentions: List<String>,
    val media: List<Media>,
    val original: OriginalPost?,
    val commentsEnabled: Boolean,
    val location: String,
    val likeCount: Int,
    val likedBy: List<User>,
    val commentCount: Int,
    val isLiked: Boolean,
    val isSaved: Boolean,
    val repostCount: Int = 0,
    /** How often it was sent or shared; only known for this person's own posts. */
    val shareCount: Int? = null,
    /** How often a reel was watched; for posts only known to their author. */
    val viewCount: Int? = null,
    val isReposted: Boolean = false,
    val canRepost: Boolean = false,
    val followsAuthor: Boolean,
    val isOwn: Boolean,
    val isEdited: Boolean,
    val createdAt: Instant,
    /** A reel's sound; null for posts and silent reels. */
    val sound: Sound? = null,
    /** Only tags the people allow others to see. */
    val tags: List<PostTag> = emptyList(),
    val audience: Audience = Audience.PUBLIC,
    val allowDownloads: Boolean = false,
    /** Off the profile and every feed: only its author still sees it. */
    val isArchived: Boolean = false,
)

/** A reel's soundtrack, which other reels may use. */
data class Sound(
    val id: String,
    val title: String,
    val creator: User,
    /** The reel it was first heard in, if that's still there. */
    val originalReelId: String?,
    val allowReuse: Boolean,
    val allowDownload: Boolean,
    /** How many reels use it, the first one included. */
    val useCount: Int,
)

data class Comment(
    val id: String,
    val author: User,
    val body: String,
    val mentions: List<String>,
    val replyCount: Int,
    val createdAt: Instant,
    val canDelete: Boolean,
    val likeCount: Int = 0,
    val isLiked: Boolean = false,
    /** From someone this person restricted, on their own post: nobody else sees it until they approve it. */
    val needsApproval: Boolean = false,
    /** Replies like that, which [replyCount] leaves out. */
    val pendingReplies: Int = 0,
)

enum class Audience(internal val value: String) {
    PUBLIC("public"),
    FOLLOWERS("followers"),
    CLOSE_FRIENDS("close_friends"),
    ;

    internal companion object {
        fun of(value: String) = entries.find { it.value == value } ?: PUBLIC
    }
}

enum class FollowStatus {
    NONE,
    PENDING,
    FOLLOWING;

    internal companion object {
        fun of(value: String) = when (value) {
            "following" -> FOLLOWING
            "pending" -> PENDING
            else -> NONE
        }
    }
}

data class Profile(
    val user: User,
    val bio: String,
    val website: String,
    val location: String,
    val isPrivate: Boolean,
    val postsCount: Int,
    val followersCount: Int,
    val followingCount: Int,
    /** `null` on your own profile. */
    val followStatus: FollowStatus?,
    val followsYou: Boolean,
    val isBlocked: Boolean,
    /** These four are by this person. The other one is never told. */
    val isMuted: Boolean = false,
    val isRestricted: Boolean = false,
    val isCloseFriend: Boolean = false,
    val isStoryHidden: Boolean = false,
    val canViewContent: Boolean,
)

/** Someone in a list of people. [followStatus] is whether you follow them, when the list says: `null` when it doesn't. */
data class Connection(val user: User, val followStatus: FollowStatus?)

/** Part of a navigation route, which finds it by name, so its name must survive shrinking. */
@Keep
enum class PeopleList { FOLLOWERS, FOLLOWING, REQUESTS, BLOCKED, RESTRICTED, MUTED, CLOSE_FRIENDS, STORY_HIDDEN }
