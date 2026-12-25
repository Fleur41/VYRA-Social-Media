package com.vyra.core.data

import androidx.paging.ExperimentalPagingApi
import androidx.paging.Pager
import androidx.paging.PagingData
import androidx.paging.map
import com.squareup.moshi.Moshi
import com.vyra.core.common.AppScope
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.database.PostDao
import com.vyra.core.database.PostEntity
import com.vyra.core.network.AltTextEditDto
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.NewPostDto
import com.vyra.core.network.NewReelDto
import com.vyra.core.network.NewTagDto
import com.vyra.core.network.Paths
import com.vyra.core.network.PostApi
import com.vyra.core.network.PostDto
import com.vyra.core.network.PostEditDto
import com.vyra.core.network.PostIdsDto
import com.vyra.core.network.ViewsDto
import com.vyra.core.network.jpegUpload
import com.vyra.core.network.videoUpload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds

/** Someone to tag in a new post; [x] and [y] are 0–1 on the photo [mediaId], or all three null for the whole post. */
data class NewTag(val username: String, val mediaId: String? = null, val x: Float? = null, val y: Float? = null)

/** How a new photo post is shared. */
data class PostOptions(
    val audience: Audience = Audience.PUBLIC,
    val commentsEnabled: Boolean = true,
    /** Off by default, as on the server: others may download it only if the creator says so. */
    val allowDownloads: Boolean = false,
    /** A place name the person typed; never coordinates. */
    val location: String = "",
    val tags: List<NewTag> = emptyList(),
    /** Sending the same one again never makes a second post. */
    val clientId: String = "",
)

/** `null` leaves something as it is. */
data class PostChanges(
    val caption: String? = null,
    val audience: Audience? = null,
    val commentsEnabled: Boolean? = null,
    val allowDownloads: Boolean? = null,
    val location: String? = null,
    /** Everyone who should be tagged from now on. */
    val tags: List<NewTag>? = null,
    /** Everything the post shows from now on, in order: its own and new uploads. What is left out is deleted. */
    val mediaIds: List<String>? = null,
)

/** How a new reel is shared. */
data class ReelOptions(
    val audience: Audience = Audience.PUBLIC,
    val commentsEnabled: Boolean = true,
    /** Off by default, as on the server: others may download it only if the creator says so. */
    val allowDownloads: Boolean = false,
    /** Another reel's sound to use instead of the video's own. */
    val soundId: String? = null,
    /** For the video's own sound: whether others may use it in their reels. */
    val allowSoundReuse: Boolean = true,
    val tags: List<NewTag> = emptyList(),
    /** Sending the same one again never makes a second post. */
    val clientId: String = "",
)

enum class ProfileGrid { POSTS, REELS, TAGGED }

interface PostRepository {
    fun home(): Flow<PagingData<Post>>
    fun reels(): Flow<PagingData<Post>>
    /** A profile's grid: everything they posted, only their reels, or posts they were tagged in. */
    fun postsOf(username: String, grid: ProfileGrid = ProfileGrid.POSTS): Flow<PagingData<Post>>

    /** An Explore grid: For You, Trending, popular reels or one topic. */
    fun explore(feed: ExploreFeed): Flow<PagingData<Post>>

    /** Posts whose captions or tags match; `#tag` means exactly that tag. */
    fun search(query: String): Flow<PagingData<Post>>

    /** Posts with the hashtag [name], without its #. */
    fun hashtag(name: String): Flow<PagingData<Post>>

    /** The cached post; call [refresh] to load or update it. `null` when it isn't cached or is gone. */
    fun post(id: String): Flow<Post?>
    suspend fun refresh(id: String): Outcome<Unit>

    /** Both show at once and go back if the server doesn't accept them. */
    suspend fun setLiked(id: String, liked: Boolean): Outcome<Unit>
    suspend fun setSaved(id: String, saved: Boolean): Outcome<Unit>

    /** Reposts the post (a repost's original), or undoes it. */
    suspend fun setReposted(id: String, reposted: Boolean): Outcome<Unit>

    /** "Not interested": removes it here and shows less like it. */
    suspend fun hide(id: String): Outcome<Unit>
    suspend fun delete(id: String): Outcome<Unit>
    suspend fun edit(id: String, changes: PostChanges): Outcome<Unit>

    /** This person's archived posts, newest first. */
    fun archive(): Flow<PagingData<Post>>

    /** Posts this person saved, the last saved first. Nobody else can see what they save. */
    fun saved(): Flow<PagingData<Post>>

    /** What this person did with posts, the latest first; only they can see these lists. */
    fun liked(): Flow<PagingData<Post>>
    fun watched(): Flow<PagingData<Post>>
    fun notInterested(): Flow<PagingData<Post>>

    /** If one fails, those before it stay done. */
    suspend fun unlikeAll(ids: List<String>): Outcome<Unit>

    /** Takes back "Not interested". */
    suspend fun showAgain(ids: List<String>): Outcome<Unit>

    /** Forgets what this person watched; view counts stay. */
    suspend fun clearWatched(): Outcome<Unit>

    /** Hides their own post from everyone else, or puts it back where it was. */
    suspend fun setArchived(id: String, archived: Boolean): Outcome<Unit>

    /** Returns the id to use in [create]. */
    suspend fun uploadPhoto(jpeg: ByteArray, altText: String): Outcome<String>

    /** Changes the description screen readers read out for an upload. */
    suspend fun describe(mediaId: String, altText: String): Outcome<Unit>
    suspend fun uploadVideo(video: LocalVideo, onProgress: (Float) -> Unit): Outcome<String>
    suspend fun create(caption: String, mediaIds: List<String>, options: PostOptions): Outcome<Unit>

    /** Others see the reel once the server has prepared its video. */
    suspend fun createReel(caption: String, mediaId: String, options: ReelOptions): Outcome<Unit>

    /** Counts a post that was on screen, or a reel that played, for a second. Sent a little later, several at once. */
    fun viewed(id: String, source: ViewSource)
}

@Singleton
internal class DefaultPostRepository @Inject constructor(
    private val api: PostApi,
    private val caller: ApiCaller,
    private val dao: PostDao,
    @param:AppScope private val scope: CoroutineScope,
    moshi: Moshi,
) : PostRepository {
    private val json = moshi.adapter(PostDto::class.java)

    // Taps are sent in order, so the last one decides what the server ends up with.
    private val taps = Mutex()

    override fun home() = list(HOME, Paths.HOME)

    override fun reels() = list(REELS, Paths.REELS)

    /** Counts posts taken out of the archive: only the server knows their place, so lists load again. */
    private val restored = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun postsOf(username: String, grid: ProfileGrid) = restored.flatMapLatest {
        when (grid) {
            ProfileGrid.POSTS -> list(userList(username), Paths.userPosts(username))
            ProfileGrid.REELS -> list(userList(username) + ":reels", Paths.userReels(username))
            ProfileGrid.TAGGED -> list(userList(username) + ":tagged", Paths.userTagged(username))
        }
    }

    override fun archive() = list("archive", Paths.ARCHIVE)

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun saved() = restored.flatMapLatest { list(SAVED, Paths.SAVED) }

    override fun liked() = list(LIKED, Paths.MY_LIKES)

    override fun watched() = list(WATCHED, Paths.VIEWED)

    override fun notInterested() = list(NOT_INTERESTED, Paths.NOT_INTERESTED)

    override suspend fun unlikeAll(ids: List<String>) = finishing {
        taps.withLock {
            inTurn(ids.chunked(MAX_IDS)) { some ->
                caller.call { api.removeLikes(PostIdsDto(some)) }.map {
                    some.forEach { id ->
                        dao.setLiked(id, false)
                        dao.takeOut(id, LIKED)
                    }
                }
            }
        }
    }

    override suspend fun showAgain(ids: List<String>) = finishing {
        inTurn(ids) { id -> caller.call { api.unhide(id) }.map { dao.takeOut(id, NOT_INTERESTED) } }
    }

    override suspend fun clearWatched() = finishing {
        // Sent later, they would bring back what is being cleared.
        synchronized(unsentViews) { unsentViews.clear() }
        caller.call { api.clearViewed() }.map { dao.clearList(WATCHED) }
    }

    override fun explore(feed: ExploreFeed) = when (feed) {
        ExploreFeed.ForYou -> list("explore:for_you", Paths.EXPLORE)
        ExploreFeed.Trending -> list("explore:trending", Paths.TRENDING_POSTS)
        ExploreFeed.Reels -> list("explore:reels", Paths.EXPLORE_REELS)
        is ExploreFeed.Topic -> list("explore:topic:${feed.slug}", Paths.exploreTopic(feed.slug))
    }

    override fun search(query: String) = list("search:${query.trim().lowercase()}", Paths.searchPosts(query.trim()))

    override fun hashtag(name: String) = list("tag:${name.lowercase()}", Paths.hashtagPosts(name))

    @OptIn(ExperimentalPagingApi::class)
    private fun list(list: String, path: String): Flow<PagingData<Post>> = Pager(
        config = pagingConfig,
        remoteMediator = PostListMediator(list, path, caller, dao, api::posts, ::toEntity),
        pagingSourceFactory = { dao.page(list) },
    ).flow.map { page -> page.map(::toPost) }

    override fun post(id: String) = dao.observe(id).map { it?.let(::toPost) }

    override suspend fun refresh(id: String): Outcome<Unit> = when (val result = caller.call { api.post(id) }) {
        is Outcome.Success -> {
            // A list of its own keeps the post cached while its screen is open.
            Outcome.Success(save(result.data))
        }
        is Outcome.Failure -> {
            if (result.error.isRefusal) dao.delete(id)
            result
        }
    }

    private suspend fun save(dto: PostDto) {
        // The server sends a reel's sound only with the reels themselves, so a single post keeps the one known here.
        val sound = dto.audio ?: dao.get(dto.id)?.let { json.fromJson(it.payload) }?.audio
        dao.savePage(ownList(dto.id), listOf(toEntity(dto.copy(audio = sound))), next = null, replace = false)
    }

    override suspend fun edit(id: String, changes: PostChanges) = finishing {
        val body = PostEditDto(
            caption = changes.caption?.trim(),
            visibility = changes.audience?.value,
            commentsEnabled = changes.commentsEnabled,
            allowDownloads = changes.allowDownloads,
            locationName = changes.location?.trim(),
            tags = changes.tags?.map { it.toDto() },
            mediaIds = changes.mediaIds,
        )
        caller.call { api.edit(id, body) }.map { save(it) }
    }

    override suspend fun setArchived(id: String, archived: Boolean) = finishing {
        val body = PostEditDto(null, null, null, null, null, null, isArchived = archived)
        caller.call { api.edit(id, body) }.map {
            save(it)
            // Its own screen may be open, so the post itself stays.
            dao.keepOnlyIn(id, ownList(id))
            if (!archived) restored.value++
        }
    }

    private fun NewTag.toDto() = NewTagDto(username, mediaId, x, y)

    override suspend fun setLiked(id: String, liked: Boolean) = finishing {
        dao.setLiked(id, liked)
        taps.withLock {
            when (val result = caller.call { if (liked) api.like(id) else api.unlike(id) }) {
                is Outcome.Success -> {
                    dao.setLikeCount(id, liked, result.data.likeCount)
                    if (liked) dao.putFirst(id, LIKED) else dao.takeOut(id, LIKED)
                    Outcome.Success(Unit)
                }
                is Outcome.Failure -> {
                    if (dao.get(id)?.liked == liked) dao.setLiked(id, !liked)
                    result
                }
            }
        }
    }

    override suspend fun setReposted(id: String, reposted: Boolean) = finishing {
        dao.setReposted(id, reposted)
        taps.withLock {
            val result = caller.call { if (reposted) api.repost(id) else api.unrepost(id) }
            if (result is Outcome.Failure && dao.get(id)?.reposted == reposted) dao.setReposted(id, !reposted)
            result.map { }
        }
    }

    override suspend fun setSaved(id: String, saved: Boolean) = finishing {
        dao.setSaved(id, saved)
        taps.withLock {
            val result = caller.call { if (saved) api.save(id) else api.unsave(id) }
            when (result) {
                // The Saved page may be open behind the post.
                is Outcome.Success -> if (saved) dao.putFirst(id, SAVED) else dao.takeOut(id, SAVED)
                is Outcome.Failure -> if (dao.get(id)?.saved == saved) dao.setSaved(id, !saved)
            }
            result
        }
    }

    override suspend fun hide(id: String) = removeAfter(id) { api.hide(id) }

    override suspend fun delete(id: String) = removeAfter(id) { api.delete(id) }

    private suspend fun removeAfter(id: String, request: suspend () -> Unit) = finishing {
        caller.call(request).also { if (it is Outcome.Success) dao.delete(id) }
    }

    override suspend fun uploadPhoto(jpeg: ByteArray, altText: String) =
        caller.call { api.upload(jpegUpload(jpeg, altText)) }.map { it.id }

    override suspend fun describe(mediaId: String, altText: String) =
        caller.call { api.describe(mediaId, AltTextEditDto(altText)) }.map { }

    override suspend fun create(caption: String, mediaIds: List<String>, options: PostOptions) = finishing {
        val body = NewPostDto(
            caption = caption.trim(),
            mediaIds = mediaIds,
            visibility = options.audience.value,
            commentsEnabled = options.commentsEnabled,
            allowDownloads = options.allowDownloads,
            locationName = options.location.trim(),
            tags = options.tags.map { it.toDto() },
            clientId = options.clientId,
        )
        caller.call { api.create(body) }
            .map { dao.prepend(toEntity(it), listOf(HOME, userList(it.author.username))) }
    }

    override suspend fun uploadVideo(video: LocalVideo, onProgress: (Float) -> Unit) =
        caller.call { api.upload(videoUpload(video.body(onProgress), altText = "")) }.map { it.id }

    override suspend fun createReel(caption: String, mediaId: String, options: ReelOptions) = finishing {
        val body = NewReelDto(
            mediaId = mediaId,
            caption = caption.trim(),
            visibility = options.audience.value,
            commentsEnabled = options.commentsEnabled,
            allowDownloads = options.allowDownloads,
            audioId = options.soundId,
            allowAudioReuse = options.allowSoundReuse,
            tags = options.tags.map { it.toDto() },
            clientId = options.clientId,
        )
        caller.call { api.createReel(body) }.map {
            val profile = userList(it.author.username)
            dao.prepend(toEntity(it), listOf(HOME, profile, "$profile:reels"))
            scope.launch { refreshUntilPrepared(it.id) }
            Unit
        }
    }

    /** Shows the video where the person sees their new reel, without them having to reload. */
    private suspend fun refreshUntilPrepared(id: String) {
        for (seconds in PREPARING_CHECKS) {
            delay(seconds.seconds)
            refresh(id)
            val post = post(id).first() ?: return
            if (post.media.none { it.videoStatus == VideoStatus.PREPARING }) return
        }
    }

    /** Where each was seen first. */
    private val unsentViews = mutableMapOf<String, ViewSource>()

    override fun viewed(id: String, source: ViewSource) {
        val first = synchronized(unsentViews) { unsentViews.isEmpty().also { unsentViews.putIfAbsent(id, source) } }
        // The others go along with the first.
        if (!first) return
        scope.launch {
            delay(VIEWS_DELAY)
            val views = synchronized(unsentViews) { unsentViews.toMap().also { unsentViews.clear() } }
            // Best effort: a lost view isn't worth bothering anyone about.
            views.keys.groupBy { views.getValue(it) }.forEach { (source, ids) ->
                ids.chunked(MAX_VIEWS).forEach { some -> caller.call { api.recordViews(ViewsDto(some, source.api)) } }
            }
        }
    }

    /** Runs to the end even if the screen that asked is closed. */
    private suspend fun <T> finishing(block: suspend () -> T): T = scope.async { block() }.await()

    private fun toEntity(dto: PostDto) = PostEntity(
        id = dto.id,
        payload = json.toJson(dto),
        liked = dto.viewerHasLiked,
        likeCount = dto.likeCount,
        saved = dto.viewerHasSaved,
        commentCount = dto.commentCount,
        authorId = dto.author.id,
        reposted = dto.viewerHasReposted,
        repostCount = dto.repostCount,
    )

    private fun toPost(entity: PostEntity): Post = checkNotNull(json.fromJson(entity.payload)).toPost().copy(
        isLiked = entity.liked,
        likeCount = entity.likeCount,
        isSaved = entity.saved,
        commentCount = entity.commentCount,
        isReposted = entity.reposted,
        repostCount = entity.repostCount,
    )

    private fun ownList(id: String) = "post:$id"

    private companion object {
        const val HOME = "home"
        const val REELS = "reels"
        const val SAVED = "saved"
        const val LIKED = "liked"
        const val WATCHED = "watched"
        const val NOT_INTERESTED = "not_interested"
        val PREPARING_CHECKS = listOf(3, 5, 10, 20, 30, 60, 120, 300)
        const val MAX_VIEWS = 50
        val VIEWS_DELAY = 5.seconds
        fun userList(username: String) = "user:${username.lowercase()}"
    }
}
