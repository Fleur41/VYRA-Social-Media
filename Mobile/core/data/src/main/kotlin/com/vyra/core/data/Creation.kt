package com.vyra.core.data

import com.vyra.core.common.AppError
import java.time.Instant
import java.util.UUID

enum class CreationKind { POST, REEL, STORY }

/** A photo or video in a [Creation]; [uri] is what was picked, or the app's own copy once kept. */
data class CreationMedia(
    val uri: String,
    val isVideo: Boolean = false,
    val altText: String = "",
    /** Set once uploaded, so trying again doesn't upload it twice. */
    val mediaId: String? = null,
    /** The description the server has for the upload. */
    val savedAltText: String = "",
    /** AURI wrote the description and it hasn't been changed since. */
    val byAuri: Boolean = false,
)

/** Someone to tag, at a point (0–1) on the photo with the uri [photo], or on the whole post when there's none. */
data class CreationTag(val user: User, val photo: String? = null, val x: Float? = null, val y: Float? = null)

/** A post, reel or story somebody is making: a draft, or on its way to the server. Fields a kind doesn't have are ignored. */
data class Creation(
    val kind: CreationKind,
    /** Goes to the server too, which never makes two posts from the same one. */
    val id: String = UUID.randomUUID().toString(),
    val caption: String = "",
    val media: List<CreationMedia> = emptyList(),
    val audience: Audience = Audience.PUBLIC,
    val allowComments: Boolean = true,
    val allowDownloads: Boolean = false,
    val location: String = "",
    val tags: List<CreationTag> = emptyList(),
    val soundId: String? = null,
    val allowSoundReuse: Boolean = true,
    /** For stories. */
    val closeFriendsOnly: Boolean = false,
    val savedAt: Instant = Instant.EPOCH,
) {
    /** Whether anything a person can see differs from [other]. */
    fun differsFrom(other: Creation) = copy(savedAt = other.savedAt) != other
}

enum class UploadStatus {
    /** For a connection, for its turn, or to try again. */
    WAITING,
    SENDING,

    /** Everything is uploaded and the server is making the post: too late to stop. */
    FINISHING,

    /** The server said no; trying the same again won't help by itself. */
    FAILED,
}

data class Upload(
    val creation: Creation,
    val status: UploadStatus,
    /** From 0 to 1, while [UploadStatus.SENDING]. */
    val progress: Float = 0f,
    /** Why it failed, or why the last try didn't work. */
    val error: AppError? = null,
)

/** How keeping a draft or an upload on the phone went. */
sealed interface Kept {
    data object Done : Kept

    /** The photo or video at [uri] can't be opened. */
    data class Unreadable(val uri: String) : Kept

    /** Most likely the phone is full. */
    data object NoRoom : Kept
}
