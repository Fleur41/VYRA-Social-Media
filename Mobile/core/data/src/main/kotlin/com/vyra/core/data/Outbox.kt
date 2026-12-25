package com.vyra.core.data

import com.vyra.core.common.AppError
import com.vyra.core.common.AppScope
import com.vyra.core.common.Outcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** Runs [Outbox.send] in the background, even if the app is closed. Provided by `:core:push`. */
interface UploadScheduler {
    /** As soon as there's a connection. Starts over if it was already planned. */
    fun schedule(id: String)
    fun cancel(id: String)
    fun cancelAll()
}

/**
 * Drafts, and posts, reels and stories on their way to the server. Both are kept on the phone, only there, until they
 * are shared, deleted or the person signs out.
 */
interface Outbox {
    /** Last saved first. */
    val drafts: Flow<List<Creation>>

    /** First shared first. */
    val uploads: Flow<List<Upload>>

    suspend fun draft(id: String): Creation?

    /** Also saves changes to a draft that has the same id. */
    suspend fun saveDraft(creation: Creation): Kept

    /** Returns once it's safe on the phone; sending goes on by itself. */
    suspend fun share(creation: Creation): Kept

    suspend fun retry(id: String)

    /** Stops an upload and keeps it as a draft. `false` if it was too late to stop. */
    suspend fun toDraft(id: String): Boolean

    /** A draft, or an upload unless it's too late to stop. */
    suspend fun delete(id: String)

    /** Tries everything that waits now, for example because the phone is online again. */
    suspend fun resume()

    /** Deletes everything when someone signs out. */
    suspend fun clear()

    /**
     * Only for the [UploadScheduler]. `false` if it should be tried again later; on the [lastTry] that is only when the
     * server can't be reached.
     */
    suspend fun send(id: String, lastTry: Boolean = false): Boolean
}

@Singleton
internal class DefaultOutbox @Inject constructor(
    private val store: CreationStore,
    private val posts: PostRepository,
    private val stories: StoryRepository,
    private val videos: VideoReader,
    private val scheduler: UploadScheduler,
    @param:AppScope private val scope: CoroutineScope,
) : Outbox {
    /** With no status it's a draft. */
    private data class Item(val creation: Creation, val status: UploadStatus?, val progress: Float = 0f, val error: AppError? = null) {
        val isActive get() = status == UploadStatus.SENDING || status == UploadStatus.FINISHING
    }

    /** `null` until read from the phone. */
    private val items = MutableStateFlow<Map<String, Item>?>(null)
    private val loading = Mutex()

    /** One upload at a time: it's faster than sharing the connection, and posts appear in the order they were shared. */
    private val line = Mutex()

    init {
        scope.launch { load() }
    }

    private suspend fun load(): Map<String, Item> = loading.withLock {
        items.value ?: store.all().associate { it.creation.id to Item(it.creation, it.status, error = it.error) }.also { items.value = it }
    }

    override val drafts = items.filterNotNull().map { all ->
        all.values.filter { it.status == null }.map { it.creation }.sortedByDescending { it.savedAt }
    }.distinctUntilChanged()

    override val uploads = items.filterNotNull().map { all ->
        all.values.mapNotNull { item -> item.status?.let { Upload(item.creation, it, item.progress, item.error) } }
            .sortedBy { it.creation.savedAt }
    }.distinctUntilChanged()

    override suspend fun draft(id: String) = load()[id]?.takeIf { it.status == null }?.creation

    override suspend fun saveDraft(creation: Creation) = keep(creation, null)

    /** Like [keep], it finishes even if the form is closed: what's kept is also sent. */
    override suspend fun share(creation: Creation) = withContext(NonCancellable) {
        keep(creation, UploadStatus.WAITING).also { if (it is Kept.Done) scheduler.schedule(creation.id) }
    }

    /** Finishes even if the form is closed. */
    private suspend fun keep(creation: Creation, status: UploadStatus?): Kept = withContext(NonCancellable) {
        load()
        store.keep(creation.copy(savedAt = Instant.now()), status) { kept ->
            items.update { it.orEmpty() + (kept.id to Item(kept, status)) }
        }
    }

    override suspend fun retry(id: String) {
        load()
        if (change(id) { if (it.status == UploadStatus.FAILED) it.copy(status = UploadStatus.WAITING, error = null) else it }) save(id)
        if (items.value?.get(id)?.status == UploadStatus.WAITING) scheduler.schedule(id)
    }

    override suspend fun toDraft(id: String): Boolean {
        if (!stop(id)) return false
        change(id) { Item(it.creation.copy(savedAt = Instant.now()), status = null) }
        save(id)
        return true
    }

    override suspend fun delete(id: String) {
        if (stop(id)) remove(id)
    }

    /** `false` if it's gone or being finished. */
    private suspend fun stop(id: String): Boolean {
        val item = load()[id] ?: return false
        if (item.status == null) return true
        if (item.status == UploadStatus.FINISHING) return false
        scheduler.cancel(id)
        return items.filterNotNull().map { it[id] }.first { it?.isActive != true } != null
    }

    override suspend fun resume() {
        load().values.filter { it.status == UploadStatus.WAITING }.sortedBy { it.creation.savedAt }.forEach { scheduler.schedule(it.creation.id) }
    }

    override suspend fun clear() {
        scheduler.cancelAll()
        loading.withLock {
            items.value = emptyMap()
            store.clear()
        }
    }

    override suspend fun send(id: String, lastTry: Boolean): Boolean {
        load()
        return line.withLock {
            // Shared already, made a draft again, or deleted meanwhile.
            if (items.value?.get(id)?.status != UploadStatus.WAITING) return true
            change(id) { it.copy(status = UploadStatus.SENDING, progress = 0f) }
            try {
                when (val result = deliver(id)) {
                    is Outcome.Success -> true.also { remove(id) }
                    is Outcome.Failure -> {
                        val again = result.error == AppError.Offline || result.error.isTemporary && !lastTry
                        change(id) { it.copy(status = if (again) UploadStatus.WAITING else UploadStatus.FAILED, error = result.error) }
                        save(id)
                        !again
                    }
                }
            } catch (e: CancellationException) {
                change(id) { if (it.isActive) it.copy(status = UploadStatus.WAITING) else it }
                throw e
            }
        }
    }

    private suspend fun deliver(id: String): Outcome<Unit> {
        val uploadedBefore = creation(id)?.media.orEmpty().any { it.mediaId != null }
        val result = attempt(id)
        // The server deletes uploads that aren't used within a day.
        if (!uploadedBefore || (result as? Outcome.Failure)?.error?.isLostUpload != true) return result
        change(id) { item -> item.copy(creation = item.creation.copy(media = item.creation.media.map { it.copy(mediaId = null) })) }
        return attempt(id)
    }

    private suspend fun attempt(id: String): Outcome<Unit> {
        val creation = creation(id) ?: return Outcome.Success(Unit)
        return when (creation.kind) {
            CreationKind.POST -> sendPost(creation)
            CreationKind.REEL -> sendReel(creation)
            CreationKind.STORY -> sendStory(creation)
        }
    }

    private suspend fun sendPost(post: Creation): Outcome<Unit> {
        post.media.forEachIndexed { index, photo ->
            val result = uploadPhoto(post.id, photo)
            if (result is Outcome.Failure) return result
            progress(post.id, (index + 1f) / post.media.size)
        }
        finishing(post.id)
        val ids = creation(post.id)?.media.orEmpty().associate { it.uri to it.mediaId }
        val options = PostOptions(
            audience = post.audience,
            commentsEnabled = post.allowComments,
            allowDownloads = post.allowDownloads,
            location = post.location,
            tags = post.tags.map { NewTag(it.user.username, ids[it.photo], it.x, it.y) },
            clientId = post.id,
        )
        return posts.create(post.caption, ids.values.filterNotNull(), options)
    }

    /** Uploads it unless that was done before; then only a changed description is sent. */
    private suspend fun uploadPhoto(id: String, photo: CreationMedia): Outcome<Unit> {
        val altText = photo.altText.trim()
        val mediaId = photo.mediaId
        val result = when {
            mediaId == null -> read(photo)?.let { posts.uploadPhoto(it, altText) } ?: Outcome.Failure(AppError.Unexpected)
            altText == photo.savedAltText -> return Outcome.Success(Unit)
            else -> posts.describe(mediaId, altText)
        }
        if (result is Outcome.Failure) return result
        uploaded(id, photo.uri) { it.copy(mediaId = (result as Outcome.Success).data as? String ?: mediaId, savedAltText = altText) }
        return Outcome.Success(Unit)
    }

    private suspend fun sendReel(reel: Creation): Outcome<Unit> {
        val video = reel.media.firstOrNull() ?: return Outcome.Failure(AppError.Unexpected)
        val mediaId = video.mediaId ?: run {
            val file = videos.read(video.uri) ?: return Outcome.Failure(AppError.Unexpected)
            when (val result = posts.uploadVideo(file) { progress(reel.id, it) }) {
                is Outcome.Success -> result.data.also { id -> uploaded(reel.id, video.uri) { it.copy(mediaId = id) } }
                is Outcome.Failure -> return result
            }
        }
        finishing(reel.id)
        val options = ReelOptions(
            audience = reel.audience,
            commentsEnabled = reel.allowComments,
            allowDownloads = reel.allowDownloads,
            soundId = reel.soundId,
            allowSoundReuse = reel.allowSoundReuse,
            tags = reel.tags.map { NewTag(it.user.username) },
            clientId = reel.id,
        )
        return posts.createReel(reel.caption, mediaId, options)
    }

    /** One request, so it's made as soon as the last of the photo or video has arrived. */
    private suspend fun sendStory(story: Creation): Outcome<Unit> {
        val media = story.media.firstOrNull() ?: return Outcome.Failure(AppError.Unexpected)
        val details = StoryDetails(story.caption, media.altText, story.closeFriendsOnly, clientId = story.id)
        if (!media.isVideo) {
            val jpeg = read(media) ?: return Outcome.Failure(AppError.Unexpected)
            finishing(story.id)
            return stories.sharePhoto(jpeg, details)
        }
        val file = videos.read(media.uri) ?: return Outcome.Failure(AppError.Unexpected)
        return stories.shareVideo(file, details) { sent -> if (sent < 1f) progress(story.id, sent) else finishing(story.id) }
    }

    private suspend fun read(photo: CreationMedia): ByteArray? = withContext(Dispatchers.IO) {
        try {
            File(photo.uri.removePrefix("file://")).readBytes()
        } catch (_: IOException) {
            null
        }
    }

    private fun creation(id: String) = items.value?.get(id)?.creation

    // One made a draft in the meantime stays a draft.
    private fun progress(id: String, sent: Float) =
        change(id) { if (it.isActive) it.copy(status = UploadStatus.SENDING, progress = sent) else it }

    private fun finishing(id: String) = change(id) { if (it.isActive) it.copy(status = UploadStatus.FINISHING, progress = 1f) else it }

    private suspend fun uploaded(id: String, uri: String, edit: (CreationMedia) -> CreationMedia) {
        change(id) { item -> item.copy(creation = item.creation.copy(media = item.creation.media.map { if (it.uri == uri) edit(it) else it })) }
        save(id)
    }

    /** Does nothing, and answers `false`, for one that's gone. */
    private fun change(id: String, edit: (Item) -> Item): Boolean {
        var found = false
        items.update { all ->
            val item = all?.get(id)
            found = item != null
            if (item == null) all else all + (id to edit(item))
        }
        return found
    }

    /** Best effort: if the phone is full, the next start of the app only knows an older state. */
    private suspend fun save(id: String) {
        val item = items.value?.get(id) ?: return
        try {
            store.write(StoredCreation(item.creation, item.status, item.error))
        } catch (_: IOException) {
            return
        }
    }

    private suspend fun remove(id: String) {
        items.update { it.orEmpty() - id }
        // Signing out or closing the form doesn't leave the files behind.
        withContext(NonCancellable) { store.delete(id) }
    }

    private val AppError.isTemporary
        get() = when (this) {
            AppError.Offline, AppError.Unexpected -> true
            is AppError.Api -> status >= 500 || status == 429 || status == 408
        }

    private val AppError.isLostUpload
        get() = this is AppError.Api && (status == 404 || "media_ids" in fields || "media_id" in fields)
}
