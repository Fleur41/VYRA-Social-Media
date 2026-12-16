package com.vyra.core.data

import androidx.paging.PagingData
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.database.PostDao
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.CommentDto
import com.vyra.core.network.NewCommentDto
import com.vyra.core.network.Paths
import com.vyra.core.network.PostApi
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

interface CommentRepository {
    /** Oldest first, without replies. */
    fun comments(postId: String): Flow<PagingData<Comment>>
    fun replies(commentId: String): Flow<PagingData<Comment>>
    suspend fun add(postId: String, body: String, replyTo: String? = null): Outcome<Comment>
    suspend fun delete(postId: String, comment: Comment): Outcome<Unit>

    /** The server's count afterwards. Sending the same twice is harmless. */
    suspend fun setLiked(commentId: String, liked: Boolean): Outcome<CommentLikes>
}

data class CommentLikes(val liked: Boolean, val count: Int)

internal class DefaultCommentRepository @Inject constructor(
    private val api: PostApi,
    private val caller: ApiCaller,
    private val dao: PostDao,
) : CommentRepository {

    override fun comments(postId: String) = apiPager(caller, Paths.comments(postId), api::comments, CommentDto::toComment)

    override fun replies(commentId: String) =
        apiPager(caller, Paths.replies(commentId), api::comments, CommentDto::toComment)

    override suspend fun add(postId: String, body: String, replyTo: String?): Outcome<Comment> =
        caller.call { api.comment(postId, NewCommentDto(body.trim(), replyTo)) }.map {
            dao.changeCommentCount(postId, 1)
            it.toComment()
        }

    override suspend fun delete(postId: String, comment: Comment): Outcome<Unit> =
        caller.call { api.deleteComment(comment.id) }.map {
            dao.changeCommentCount(postId, -1 - comment.replyCount)
        }

    override suspend fun setLiked(commentId: String, liked: Boolean): Outcome<CommentLikes> =
        caller.call { if (liked) api.likeComment(commentId) else api.unlikeComment(commentId) }
            .map { CommentLikes(it.liked, it.likeCount) }
}
