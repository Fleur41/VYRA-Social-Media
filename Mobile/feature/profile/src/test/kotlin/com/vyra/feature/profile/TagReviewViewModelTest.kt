package com.vyra.feature.profile

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.PendingTag
import com.vyra.core.data.PostTag
import com.vyra.core.data.TagRepository
import com.vyra.core.data.User
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeTags : TagRepository {
    val calls = mutableListOf<String>()
    var answer: Outcome<Unit> = Outcome.Success(Unit)
    var gate: CompletableDeferred<Unit>? = null

    override fun pending() = flowOf(PagingData.empty<PendingTag>())
    override suspend fun tagsOf(postId: String) = Outcome.Success(emptyList<PostTag>())
    override suspend fun suggest(query: String) = Outcome.Success(emptyList<User>())
    override suspend fun approve(postId: String) = reply("approve $postId")
    override suspend fun remove(postId: String) = reply("remove $postId")

    private suspend fun reply(call: String): Outcome<Unit> {
        calls += call
        gate?.await()
        return answer
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TagReviewViewModelTest {
    private val tags = FakeTags()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `answered tags leave the list`() {
        val model = TagReviewViewModel(tags)
        model.approve("t1", "p1")
        model.remove("t2", "p2")
        assertEquals(listOf("approve p1", "remove p2"), tags.calls)
        assertEquals(setOf("t1", "t2"), model.state.value.gone)
    }

    @Test fun `a second tap waits for the first`() {
        tags.gate = CompletableDeferred()
        val model = TagReviewViewModel(tags)
        model.approve("t1", "p1")
        model.remove("t1", "p1")
        assertEquals(listOf("approve p1"), tags.calls)
        tags.gate!!.complete(Unit)
        assertTrue(model.state.value.busy.isEmpty())
    }

    @Test fun `a failure keeps the tag and says why`() {
        tags.answer = Outcome.Failure(AppError.Offline)
        val model = TagReviewViewModel(tags)
        model.approve("t1", "p1")
        assertTrue(model.state.value.gone.isEmpty())
        assertEquals(AppError.Offline, model.state.value.error)
        model.errorShown()
        assertNull(model.state.value.error)
    }

    @Test fun `a tag the author already took away leaves the list too`() {
        tags.answer = Outcome.Failure(AppError.Api(404, "not_found", "You aren't tagged in this post."))
        val model = TagReviewViewModel(tags)
        model.approve("t1", "p1")
        assertEquals(setOf("t1"), model.state.value.gone)
    }
}
