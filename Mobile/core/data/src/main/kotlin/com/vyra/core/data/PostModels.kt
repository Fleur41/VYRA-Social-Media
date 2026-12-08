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

data class Media(
    val id: String,
    /** What to show: the photo, or the first frame of a video. */
    val imageUrl: String?,
    val isVideo: Boolean,
    val altText: String,
    val aspectRatio: Float,
)

data class OriginalPost(val id: String, val author: User, val caption: String, val media: List<Media>)

data class Post(
    val id: String,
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
    val isOwn: Boolean,
    val isEdited: Boolean,
    val createdAt: Instant,
)

data class Comment(
    val id: String,
    val author: User,
    val body: String,
    val mentions: List<String>,
    val replyCount: Int,
    val createdAt: Instant,
    val canDelete: Boolean,
)

enum class Audience(internal val value: String) {
    PUBLIC("public"),
    FOLLOWERS("followers"),
    CLOSE_FRIENDS("close_friends"),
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
    val canViewContent: Boolean,
)

/** Part of a navigation route, which finds it by name, so its name must survive shrinking. */
@Keep
enum class PeopleList { FOLLOWERS, FOLLOWING, REQUESTS, BLOCKED }
