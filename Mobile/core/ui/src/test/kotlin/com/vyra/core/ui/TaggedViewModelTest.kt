package com.vyra.core.ui

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Account
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.PendingTag
import com.vyra.core.data.PostTag
import com.vyra.core.data.PostRepository
import com.vyra.core.data.TagRepository
import com.vyra.core.data.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
class TaggedViewModelTest {
    private val calls = mutableListOf<String>()
    private var answer: Outcome<Unit> = Outcome.Success(Unit)
    private val tags = object : TagRepository {
        override fun pending() = flowOf(PagingData.empty<PendingTag>())
        override suspend fun tagsOf(postId: String) = Outcome.Success(emptyList<PostTag>())
        override suspend fun suggest(query: String) = Outcome.Success(emptyList<User>())
        override suspend fun approve(postId: String) = Outcome.Success(Unit)
        override suspend fun remove(postId: String) = answer.also { calls += "remove $postId" }
    }

    /** Only answers what the view model asks. */
    private inline fun <reified T> fake(crossinline reply: (String, List<Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args -> reply(method.name, args?.toList().orEmpty()) } as T

    private val posts = fake<PostRepository> { name, args ->
        check(name == "refresh")
        calls += "refresh ${args[0]}"
        Outcome.Success(Unit)
    }
    private val accounts = fake<AccountRepository> { _, _ -> flowOf<Account?>(null) }
    private val model by lazy { TaggedViewModel(tags, posts, accounts) }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `removing yourself loads the post again without you`() {
        model.removeMe("p1")
        assertEquals(listOf("remove p1", "refresh p1"), calls)
        assertEquals(setOf("p1"), model.state.value.removedFrom)
    }

    @Test fun `a tag the author already took away counts as removed`() {
        answer = Outcome.Failure(AppError.Api(404, "not_found", "You aren't tagged in this post."))
        model.removeMe("p1")
        assertEquals(setOf("p1"), model.state.value.removedFrom)
        assertEquals(null, model.state.value.error)
    }

    @Test fun `a failure keeps the tag and says why`() {
        answer = Outcome.Failure(AppError.Offline)
        model.removeMe("p1")
        assertTrue(model.state.value.removedFrom.isEmpty())
        assertEquals(AppError.Offline, model.state.value.error)
        assertEquals(listOf("remove p1"), calls)
    }
}
