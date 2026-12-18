package com.vyra.core.data

import androidx.paging.PagingData
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.Paths
import com.vyra.core.network.PendingTagDto
import com.vyra.core.network.TagApi
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import javax.inject.Inject

/** Someone tagged this person in a post; nobody else sees it until it's approved. */
data class PendingTag(
    val id: String,
    val postId: String,
    val thumbnailUrl: String?,
    val taggedBy: User,
    val createdAt: Instant,
)

interface TagRepository {
    fun pending(): Flow<PagingData<PendingTag>>

    /** Everyone tagged in this person's own post, with those who haven't approved it yet. */
    suspend fun tagsOf(postId: String): Outcome<List<PostTag>>

    /** People this person may tag whose name or username starts with [query], people they follow first. */
    suspend fun suggest(query: String): Outcome<List<User>>

    /** Shows the tag on the post and on this person's profile. */
    suspend fun approve(postId: String): Outcome<Unit>

    /** For good: the author can't tag this person in that post again. */
    suspend fun remove(postId: String): Outcome<Unit>
}

internal class DefaultTagRepository @Inject constructor(
    private val api: TagApi,
    private val caller: ApiCaller,
) : TagRepository {
    override fun pending() = apiPager(caller, Paths.PENDING_TAGS, api::pending, PendingTagDto::toPendingTag)

    override suspend fun tagsOf(postId: String) = caller.call { api.tagsOf(postId) }.map { tags ->
        tags.map { PostTag(it.user.toUser(), it.mediaId, it.x, it.y, isPending = it.status == "pending") }
    }

    override suspend fun suggest(query: String) = caller.call { api.suggest(query.trim()) }.map { all -> all.map { it.toUser() } }

    override suspend fun approve(postId: String) = caller.call { api.approve(postId) }

    override suspend fun remove(postId: String) = caller.call { api.remove(postId) }
}

private fun PendingTagDto.toPendingTag() = PendingTag(id, postId, thumbnailUrl, taggedBy.toUser(), instant(createdAt))
