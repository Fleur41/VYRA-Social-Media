package com.vyra.core.data

import android.content.Context
import com.squareup.moshi.JsonClass
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import com.vyra.core.common.AppError
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

/** On the phone, a draft has no [status]. */
internal data class StoredCreation(val creation: Creation, val status: UploadStatus?, val error: AppError? = null)

/**
 * Drafts and uploads in the app's private storage, a folder for each: the photos or video, copied because a picked
 * one can't be opened any more once the app has been closed, and a description of the rest.
 */
internal class CreationStore(
    private val root: File,
    private val photos: PhotoEncoder,
    private val videos: VideoReader,
    moshi: Moshi,
) {
    @Inject constructor(@ApplicationContext context: Context, photos: PhotoEncoder, videos: VideoReader, moshi: Moshi) :
        this(File(context.filesDir, "creations"), photos, videos, moshi)

    private val json = moshi.adapter(CreationJson::class.java)

    suspend fun all(): List<StoredCreation> = withContext(Dispatchers.IO) {
        root.listFiles().orEmpty().mapNotNull { folder ->
            // Without a readable description, it's what was left when the app was closed halfway.
            read(folder) ?: null.also { folder.deleteRecursively() }
        }
    }

    private fun read(folder: File): StoredCreation? = try {
        File(folder, DESCRIPTION).takeIf { it.exists() }?.readText()?.let(json::fromJson)?.toStored(folder)
    } catch (_: IOException) {
        null
    } catch (_: JsonDataException) {
        null
    }

    /** Copies what isn't here yet; [onKept] gets the creation with its own files before anything old is removed. */
    suspend fun keep(creation: Creation, status: UploadStatus?, onKept: (Creation) -> Unit): Kept = withContext(Dispatchers.IO) {
        val folder = File(root, creation.id)
        try {
            folder.mkdirs()
            val copies = creation.media.associate { media ->
                media.uri to (copy(media, folder) ?: return@withContext Kept.Unreadable(media.uri).also { tidy(folder) })
            }
            val kept = creation.copy(
                media = creation.media.map { it.copy(uri = copies.getValue(it.uri).uri) },
                tags = creation.tags.map { it.copy(photo = it.photo?.let(copies::get)?.uri) },
            )
            write(StoredCreation(kept, status))
            onKept(kept)
            tidy(folder)
            Kept.Done
        } catch (_: IOException) {
            tidy(folder)
            Kept.NoRoom
        }
    }

    /** Deletes files its description doesn't mention, or all of them if there is no description. */
    private fun tidy(folder: File) {
        val stored = read(folder) ?: return folder.deleteRecursively().let { }
        val used = stored.creation.media.map { it.uri.substringAfterLast('/') } + DESCRIPTION
        folder.listFiles().orEmpty().filter { it.name !in used }.forEach { it.delete() }
    }

    /** `null` if it can't be opened. Running out of room throws. */
    private suspend fun copy(media: CreationMedia, folder: File): File? {
        if (media.uri.startsWith(folder.uri)) return File(folder, media.uri.substringAfterLast('/')).takeIf { it.exists() }
        val name = UUID.randomUUID().toString()
        if (!media.isVideo) {
            // Already the size it's uploaded in, and without the photo's metadata.
            return photos.encode(media.uri)?.let { jpeg -> File(folder, "$name.jpg").apply { writeBytes(jpeg) } }
        }
        val video = videos.read(media.uri) ?: return null
        val ending = VIDEO_TYPES.entries.find { it.value == video.mimeType }?.key ?: return null
        val source = try {
            video.open()
        } catch (_: IOException) {
            return null
        }
        return File(folder, "$name.$ending").apply { outputStream().use { out -> source.use { it.copyTo(out) } } }
    }

    /** Written beside the old one first, so closing the app halfway never loses it. */
    suspend fun write(stored: StoredCreation): Unit = withContext(Dispatchers.IO) {
        val folder = File(root, stored.creation.id)
        val fresh = File(folder, "$DESCRIPTION.new")
        fresh.writeText(json.toJson(stored.toJson()))
        if (!fresh.renameTo(File(folder, DESCRIPTION))) throw IOException("Couldn't save ${stored.creation.id}")
    }

    suspend fun delete(id: String): Unit = withContext(Dispatchers.IO) { File(root, id).deleteRecursively() }

    suspend fun clear(): Unit = withContext(Dispatchers.IO) { root.deleteRecursively() }

    private companion object {
        const val DESCRIPTION = "creation.json"
    }
}

private val File.uri get() = "file://$absolutePath"

// Stored apart from the app's own classes, so changing those can't make old drafts unreadable.
// New fields need a default value.

@JsonClass(generateAdapter = true)
internal data class CreationJson(
    val id: String,
    val kind: String,
    val status: String?,
    val caption: String,
    val media: List<MediaJson>,
    val audience: String,
    val allowComments: Boolean,
    val allowDownloads: Boolean,
    val location: String,
    val tags: List<TagJson>,
    val soundId: String?,
    val allowSoundReuse: Boolean,
    val closeFriendsOnly: Boolean,
    val savedAt: Long,
    val error: ErrorJson? = null,
)

@JsonClass(generateAdapter = true)
internal data class MediaJson(
    val file: String,
    val isVideo: Boolean,
    val altText: String,
    val mediaId: String?,
    val savedAltText: String,
    val byAuri: Boolean,
)

@JsonClass(generateAdapter = true)
internal data class TagJson(
    val userId: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String?,
    val isVerified: Boolean,
    val photo: String?,
    val x: Float?,
    val y: Float?,
)

@JsonClass(generateAdapter = true)
internal data class ErrorJson(val status: Int, val code: String, val message: String)

private fun StoredCreation.toJson() = CreationJson(
    id = creation.id,
    kind = creation.kind.name,
    status = status?.name,
    caption = creation.caption,
    // Only names: the folder's full path can change when the app is moved or restored.
    media = creation.media.map { MediaJson(it.uri.substringAfterLast('/'), it.isVideo, it.altText, it.mediaId, it.savedAltText, it.byAuri) },
    audience = creation.audience.value,
    allowComments = creation.allowComments,
    allowDownloads = creation.allowDownloads,
    location = creation.location,
    tags = creation.tags.map { tag ->
        with(tag.user) { TagJson(id, username, displayName, avatarUrl, isVerified, tag.photo?.substringAfterLast('/'), tag.x, tag.y) }
    },
    soundId = creation.soundId,
    allowSoundReuse = creation.allowSoundReuse,
    closeFriendsOnly = creation.closeFriendsOnly,
    savedAt = creation.savedAt.toEpochMilli(),
    error = (error as? AppError.Api)?.let { ErrorJson(it.status, it.code, it.reason) },
)

private fun CreationJson.toStored(folder: File): StoredCreation? {
    fun uri(name: String) = "${folder.uri}/$name"
    return StoredCreation(
        creation = Creation(
            kind = CreationKind.entries.find { it.name == kind } ?: return null,
            id = id,
            caption = caption,
            media = media.map { CreationMedia(uri(it.file), it.isVideo, it.altText, it.mediaId, it.savedAltText, it.byAuri) },
            audience = Audience.of(audience),
            allowComments = allowComments,
            allowDownloads = allowDownloads,
            location = location,
            tags = tags.map {
                CreationTag(User(it.userId, it.username, it.displayName, it.avatarUrl, it.isVerified), it.photo?.let(::uri), it.x, it.y)
            },
            soundId = soundId,
            allowSoundReuse = allowSoundReuse,
            closeFriendsOnly = closeFriendsOnly,
            savedAt = Instant.ofEpochMilli(savedAt),
        ),
        // Whatever was being sent when the app was closed waits to be sent again.
        status = status?.let { if (it == UploadStatus.FAILED.name) UploadStatus.FAILED else UploadStatus.WAITING },
        error = error?.let { AppError.Api(it.status, it.code, it.message) },
    )
}

/** The server's reason for a field says more than its general message. */
private val AppError.Api.reason get() = fields.values.firstOrNull() ?: message
