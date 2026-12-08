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
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.NewPostDto
import com.vyra.core.network.Paths
import com.vyra.core.network.PostApi
import com.vyra.core.network.PostDto
import com.vyra.core.network.jpegUpload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

interface PostRepository {
    fun home(): Flow<PagingData<Post>>
    fun postsOf(username: String): Flow<PagingData<Post>>

    /** The cached post; call [refresh] to load or update it. `null` when it isn't cached or is gone. */
    fun post(id: String): Flow<Post?>
    suspend fun refresh(id: String): Outcome<Unit>

    /** Both show at once and go back if the server doesn't accept them. */
    suspend fun setLiked(id: String, liked: Boolean): Outcome<Unit>
    suspend fun setSaved(id: String, saved: Boolean): Outcome<Unit>

    /** "Not interested": removes it here and shows less like it. */
    suspend fun hide(id: String): Outcome<Unit>
    suspend fun delete(id: String): Outcome<Unit>

    /** Returns the id to use in [create]. */
    suspend fun uploadPhoto(jpeg: ByteArray, altText: String): Outcome<String>
    suspend fun create(caption: String, mediaIds: List<String>, audience: Audience, commentsEnabled: Boolean): Outcome<Unit>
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

    override fun postsOf(username: String) = list(userList(username), Paths.userPosts(username))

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
            Outcome.Success(dao.savePage("post:$id", listOf(toEntity(result.data)), next = null, replace = false))
        }
        is Outcome.Failure -> {
            if (result.error.isRefusal) dao.delete(id)
            result
        }
    }

    override suspend fun setLiked(id: String, liked: Boolean) = finishing {
        dao.setLiked(id, liked)
        taps.withLock {
            when (val result = caller.call { if (liked) api.like(id) else api.unlike(id) }) {
                is Outcome.Success -> Outcome.Success(dao.setLikeCount(id, liked, result.data.likeCount))
                is Outcome.Failure -> {
                    if (dao.get(id)?.liked == liked) dao.setLiked(id, !liked)
                    result
                }
            }
        }
    }

    override suspend fun setSaved(id: String, saved: Boolean) = finishing {
        dao.setSaved(id, saved)
        taps.withLock {
            val result = caller.call { if (saved) api.save(id) else api.unsave(id) }
            if (result is Outcome.Failure && dao.get(id)?.saved == saved) dao.setSaved(id, !saved)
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

    override suspend fun create(
        caption: String,
        mediaIds: List<String>,
        audience: Audience,
        commentsEnabled: Boolean,
    ) = finishing {
        caller.call { api.create(NewPostDto(caption.trim(), mediaIds, audience.value, commentsEnabled)) }
            .map { dao.prepend(toEntity(it), listOf(HOME, userList(it.author.username))) }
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
    )

    private fun toPost(entity: PostEntity): Post = checkNotNull(json.fromJson(entity.payload)).toPost().copy(
        isLiked = entity.liked,
        likeCount = entity.likeCount,
        isSaved = entity.saved,
        commentCount = entity.commentCount,
    )

    private companion object {
        const val HOME = "home"
        fun userList(username: String) = "user:${username.lowercase()}"
    }
}
