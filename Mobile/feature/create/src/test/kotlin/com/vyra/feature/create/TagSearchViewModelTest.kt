package com.vyra.feature.create

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.PendingTag
import com.vyra.core.data.PostTag
import com.vyra.core.data.TagRepository
import com.vyra.core.data.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TagSearchViewModelTest {
    private val asked = mutableListOf<String>()
    private var answer: Outcome<List<User>> = Outcome.Success(listOf(User("1", "amina", "Amina", null, false)))
    private val tags = object : TagRepository {
        override fun pending() = flowOf(PagingData.empty<PendingTag>())
        override suspend fun tagsOf(postId: String) = Outcome.Success(emptyList<PostTag>())
        override suspend fun suggest(query: String) = answer.also { asked += query }
        override suspend fun approve(postId: String) = Outcome.Success(Unit)
        override suspend fun remove(postId: String) = Outcome.Success(Unit)
    }

    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `waits for a pause in typing, and an empty search asks nothing`() = runTest {
        val model = TagSearchViewModel(tags)
        backgroundScope.launch { model.state.collect {} }
        listOf("a", "am", "ami ").forEach {
            model.onQuery(it)
            advanceTimeBy(100)
        }
        advanceTimeBy(400)
        assertEquals(listOf("ami"), asked)
        assertEquals(listOf("amina"), model.state.value.people?.map { it.username })
        model.onQuery("")
        runCurrent()
        assertNull(model.state.value.people)
        assertEquals(1, asked.size)
    }

    @Test fun `a failed search can be tried again`() = runTest {
        answer = Outcome.Failure(AppError.Offline)
        val model = TagSearchViewModel(tags)
        backgroundScope.launch { model.state.collect {} }
        model.onQuery("ami")
        advanceTimeBy(400)
        assertEquals(AppError.Offline, model.state.value.error)
        answer = Outcome.Success(emptyList())
        model.retry()
        advanceTimeBy(400)
        assertEquals(emptyList<User>(), model.state.value.people)
    }
}
