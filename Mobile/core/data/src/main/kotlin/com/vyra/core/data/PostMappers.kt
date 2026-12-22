package com.vyra.core.data

import com.vyra.core.network.CommentDto
import com.vyra.core.network.MediaDto
import com.vyra.core.network.PostDto
import com.vyra.core.network.ProfileDto
import com.vyra.core.network.SoundDto
import com.vyra.core.network.UserDto
import java.time.Instant
import java.time.OffsetDateTime

internal fun UserDto.toUser() = User(id, username, displayName, avatarUrl, isVerified)

internal fun MediaDto.toMedia(): Media {
    val isVideo = mediaType == "video"
    val status = VideoStatus.of(processingStatus)
    return Media(
        id = id,
        imageUrl = if (isVideo) thumbnailUrl else url,
        isVideo = isVideo,
        // 720p is sharp enough for a phone, and lighter on mobile data than the full size.
        videoUrl = if (isVideo && status == VideoStatus.READY) {
            renditions.firstOrNull { it.label == "720p" }?.url ?: url
        } else {
            null
        },
        videoStatus = status,
        videoError = processingError,
        altText = altText,
        aspectRatio = aspectRatio(width, height),
    )
}

internal fun PostDto.toPost() = Post(
    id = id,
    isReel = kind == "reel",
    author = author.toUser(),
    caption = caption,
    mentions = mentions.map { it.username },
    media = media.map { it.toMedia() },
    original = repostOf?.let { OriginalPost(it.id, it.author.toUser(), it.caption, it.media.map(MediaDto::toMedia)) },
    commentsEnabled = commentsEnabled,
    location = locationName,
    likeCount = likeCount,
    likedBy = likedBy.map { it.toUser() },
    commentCount = commentCount,
    isLiked = viewerHasLiked,
    isSaved = viewerHasSaved,
    repostCount = repostCount,
    shareCount = shareCount,
    viewCount = viewCount,
    isReposted = viewerHasReposted,
    canRepost = canRepost,
    followsAuthor = viewerFollowsAuthor,
    isOwn = isOwn,
    isEdited = editedAt != null,
    createdAt = instant(createdAt),
    sound = audio?.toSound(),
    tags = tags.map { PostTag(it.user.toUser(), it.mediaId, it.x, it.y) },
    audience = Audience.of(visibility),
    allowDownloads = allowDownloads,
    isArchived = isArchived,
)

internal fun SoundDto.toSound() = Sound(
    id = id,
    title = title,
    creator = creator.toUser(),
    originalReelId = originalReelId,
    allowReuse = allowReuse,
    allowDownload = allowDownload,
    useCount = useCount,
)

internal fun CommentDto.toComment() = Comment(
    id = id,
    author = author.toUser(),
    body = body,
    mentions = mentions.map { it.username },
    replyCount = replyCount,
    createdAt = instant(createdAt),
    canDelete = canDelete,
    likeCount = likeCount,
    isLiked = viewerHasLiked,
    needsApproval = needsApproval,
    pendingReplies = pendingReplyCount,
)

internal fun ProfileDto.toProfile() = Profile(
    user = User(id, username, displayName, avatarUrl, isVerified),
    bio = bio,
    website = website,
    location = location,
    isPrivate = isPrivate,
    postsCount = postsCount,
    followersCount = followersCount,
    followingCount = followingCount,
    followStatus = relationship?.let { FollowStatus.of(it.followStatus) },
    followsYou = relationship?.followsYou == true,
    isBlocked = relationship?.isBlocked == true,
    isMuted = relationship?.isMuted == true,
    isRestricted = relationship?.isRestricted == true,
    isCloseFriend = relationship?.isCloseFriend == true,
    isStoryHidden = relationship?.isStoryHidden == true,
    canViewContent = canViewContent,
)

internal fun instant(text: String): Instant = OffsetDateTime.parse(text).toInstant()

internal fun aspectRatio(width: Int?, height: Int?): Float =
    if (width != null && height != null && width > 0 && height > 0) width.toFloat() / height else 1f
