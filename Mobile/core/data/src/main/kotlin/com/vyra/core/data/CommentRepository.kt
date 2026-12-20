package com.vyra.core.data

import androidx.paging.PagingData
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.database.PostDao
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.CommentDto
import com.vyra.core.network.CommentIdsDto
import com.vyra.core.network.MyCommentDto
import com.vyra.core.network.NewCommentDto
import com.vyra.core.network.Paths
import com.vyra.core.network.PostApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

interface CommentRepository {
    /** Oldest first, without replies. */
    fun comments(postId: String): Flow<PagingData<Comment>>
    fun replies(commentId: String): Flow<PagingData<Comment>>
    suspend fun add(postId: String, body: String, replyTo: String? = null): Outcome<Comment>
    suspend fun delete(postId: String, comment: Comment): Outcome<Unit>

    /** Shows everyone a comment that [Comment.needsApproval]. */
    suspend fun approve(postId: String, comment: Comment): Outcome<Unit>

    /** The server's count afterwards. Sending the same twice is harmless. */
    suspend fun setLiked(commentId: String, liked: Boolean): Outcome<CommentLikes>

    /** This person's comments and replies, newest first. Loads again when they write or delete one. */
    fun mine(): Flow<PagingData<MyComment>>

    /** Replies to them go too. If one request fails, those before it stay done. */
    suspend fun deleteMine(comments: List<MyComment>): Outcome<Unit>
}

/** A comment this person wrote, with its post's author and picture. */
data class MyComment(
    val id: String,
    val postId: String,
    /** The comment this answers, or `null`. */
    val parentId: String?,
    val body: String,
    val replyCount: Int,
    val likeCount: Int,
    val createdAt: Instant,
    val postAuthor: User,
    val thumbnailUrl: String?,
)

data class CommentLikes(val liked: Boolean, val count: Int)

@Singleton
internal class DefaultCommentRepository @Inject constructor(
    private val api: PostApi,
    private val caller: ApiCaller,
    private val dao: PostDao,
) : CommentRepository {
    /** Goes up when this person writes or deletes a comment. */
    private val changes = MutableStateFlow(0)

    override fun comments(postId: String) = apiPager(caller, Paths.comments(postId), api::comments, CommentDto::toComment)

    override fun replies(commentId: String) =
        apiPager(caller, Paths.replies(commentId), api::comments, CommentDto::toComment)

    override suspend fun add(postId: String, body: String, replyTo: String?): Outcome<Comment> =
        caller.call { api.comment(postId, NewCommentDto(body.trim(), replyTo)) }.map {
            dao.changeCommentCount(postId, 1)
            changes.update { it + 1 }
            it.toComment()
        }

    override suspend fun delete(postId: String, comment: Comment): Outcome<Unit> =
        caller.call { api.deleteComment(comment.id) }.map {
            // One that waits for approval was never counted.
            dao.changeCommentCount(postId, (if (comment.needsApproval) 0 else -1) - comment.replyCount)
            changes.update { it + 1 }
        }

    override suspend fun approve(postId: String, comment: Comment): Outcome<Unit> =
        caller.call { api.approveComment(comment.id) }.map { dao.changeCommentCount(postId, 1) }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun mine() = changes.flatMapLatest {
        apiPager(caller, Paths.MY_COMMENTS, api::myComments, MyCommentDto::toMyComment)
    }

    override suspend fun deleteMine(comments: List<MyComment>): Outcome<Unit> {
        val ids = comments.mapTo(mutableSetOf()) { it.id }
        return inTurn(comments.chunked(MAX_IDS)) { some ->
            caller.call { api.removeComments(CommentIdsDto(some.map { it.id })) }.map {
                // A reply whose thread goes too is already in that thread's count.
                some.filter { it.parentId !in ids }.forEach { dao.changeCommentCount(it.postId, -1 - it.replyCount) }
            }
        }.also { changes.update { it + 1 } }
    }

    override suspend fun setLiked(commentId: String, liked: Boolean): Outcome<CommentLikes> =
        caller.call { if (liked) api.likeComment(commentId) else api.unlikeComment(commentId) }
            .map { CommentLikes(it.liked, it.likeCount) }
}

private fun MyCommentDto.toMyComment() =
    MyComment(id, postId, parentId, body, replyCount, likeCount, instant(createdAt), postAuthor.toUser(), thumbnailUrl)
