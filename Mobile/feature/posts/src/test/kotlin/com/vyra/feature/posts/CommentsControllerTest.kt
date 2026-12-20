package com.vyra.feature.posts

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Account
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.Comment
import com.vyra.core.data.CommentLikes
import com.vyra.core.data.CommentRepository
import com.vyra.core.data.MyComment
import com.vyra.core.data.User
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.time.Instant

private class FakeComments : CommentRepository {
    /** What the server says next; null waits for [answer]. */
    var reply: Outcome<CommentLikes>? = null
    var answer = CompletableDeferred<Outcome<CommentLikes>>()
    val sent = mutableListOf<Boolean>()

    override fun comments(postId: String): Flow<PagingData<Comment>> = flowOf(PagingData.empty())
    var repliesLoaded = 0
    override fun replies(commentId: String): Flow<PagingData<Comment>> = flowOf(PagingData.empty<Comment>()).also { repliesLoaded++ }
    override suspend fun add(postId: String, body: String, replyTo: String?) = error("unused")
    override suspend fun delete(postId: String, comment: Comment) = error("unused")
    val approved = mutableListOf<String>()
    var approval: Outcome<Unit> = Outcome.Success(Unit)
    override suspend fun approve(postId: String, comment: Comment) = approval.also { approved += comment.id }
    override fun mine() = flowOf(PagingData.empty<MyComment>())
    override suspend fun deleteMine(comments: List<MyComment>) = error("unused")
    override suspend fun setLiked(commentId: String, liked: Boolean): Outcome<CommentLikes> {
        sent += liked
        return reply ?: answer.await()
    }
}

private class FakeAccounts : AccountRepository by stubAccounts() {
    override val account = MutableStateFlow<Account?>(null)
}

private fun stubAccounts(): AccountRepository = java.lang.reflect.Proxy.newProxyInstance(
    AccountRepository::class.java.classLoader,
    arrayOf(AccountRepository::class.java),
) { _, method, _ -> error(method.name) } as AccountRepository

private val comment = Comment(
    id = "c1",
    author = User("u1", "amina", "Amina", null, false),
    body = "Nice",
    mentions = emptyList(),
    replyCount = 0,
    createdAt = Instant.EPOCH,
    canDelete = false,
    likeCount = 4,
    isLiked = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class CommentsControllerTest {
    private val repo = FakeComments()
    private val scope = TestScope(UnconfinedTestDispatcher())
    private val controller = CommentsController("p1", repo, FakeAccounts(), scope)

    @Test fun `a heart shows at once, then the server's count`() = scope.run {
        controller.toggleLike(comment)
        assertEquals(CommentLikes(true, 5), controller.likes.value["c1"])
        repo.answer.complete(Outcome.Success(CommentLikes(true, 7)))
        advanceUntilIdle()
        assertEquals(CommentLikes(true, 7), controller.likes.value["c1"])
        assertEquals(listOf(true), repo.sent)
    }

    @Test fun `a refused like goes back and says why`() = scope.run {
        repo.reply = Outcome.Failure(AppError.Offline)
        controller.toggleLike(comment)
        advanceUntilIdle()
        assertEquals(CommentLikes(false, 4), controller.likes.value["c1"])
        assertNotNull(controller.composer.value.error)
    }

    @Test fun `an approved reply loads its thread again, a refused one says why`() = scope.run {
        val waiting = comment.copy(id = "r1", needsApproval = true)
        controller.toggleThread("c1")
        controller.approve(waiting, threadId = "c1")
        advanceUntilIdle()
        assertEquals(listOf("r1"), repo.approved)
        assertEquals(2, repo.repliesLoaded)
        repo.approval = Outcome.Failure(AppError.Offline)
        controller.approve(waiting, threadId = "c1")
        advanceUntilIdle()
        assertNotNull(controller.composer.value.error)
        assertEquals(2, repo.repliesLoaded)
    }

    @Test fun `tapping twice quickly ends unliked, sent in order`() = scope.run {
        controller.toggleLike(comment)
        controller.toggleLike(comment)
        assertEquals(CommentLikes(false, 4), controller.likes.value["c1"])
        // The first answer arrives after the second tap: it mustn't bring the heart back.
        repo.reply = Outcome.Success(CommentLikes(false, 4))
        repo.answer.complete(Outcome.Success(CommentLikes(true, 5)))
        advanceUntilIdle()
        assertEquals(CommentLikes(false, 4), controller.likes.value["c1"])
        assertEquals(listOf(true, false), repo.sent)
    }
}
