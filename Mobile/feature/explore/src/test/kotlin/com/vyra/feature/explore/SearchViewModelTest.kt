package com.vyra.feature.explore

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Hashtag
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.PostRepository
import com.vyra.core.data.RecentSearch
import com.vyra.core.data.SearchRepository
import com.vyra.core.data.SearchTop
import com.vyra.core.data.Topic
import com.vyra.core.data.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

private class FakeSearch : SearchRepository {
    override val recent = MutableStateFlow(emptyList<RecentSearch>())
    var answer: Outcome<SearchTop> = Outcome.Success(SearchTop(emptyList(), listOf(Hashtag("run", 3))))
    val asked = mutableListOf<String>()

    override suspend fun remember(search: RecentSearch) {
        recent.value = listOf(search) + recent.value
    }
    override suspend fun forget(search: RecentSearch) {
        recent.value = recent.value - search
    }
    override suspend fun forgetAll() {
        recent.value = emptyList()
    }
    override suspend fun top(query: String) = answer.also { asked += query }
    override fun hashtags(query: String): Flow<PagingData<Hashtag>> = flowOf(PagingData.empty())
    override suspend fun topics() = Outcome.Success(listOf(Topic("music", "Music")))
    override suspend fun clear() = forgetAll()
}

private inline fun <reified T : Any> stub(): T = java.lang.reflect.Proxy.newProxyInstance(
    T::class.java.classLoader,
    arrayOf(T::class.java),
) { _, method, _ -> error(method.name) } as T

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val search = FakeSearch()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = SearchViewModel(stub<PeopleRepository>(), stub<PostRepository>(), search)

    @Test fun `topics load for the chips`() = runTest(dispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()
        assertEquals(listOf(Topic("music", "Music")), viewModel.topics.value)
    }

    @Test fun `top results wait for typing to pause and need two letters`() = runTest(dispatcher) {
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.top.collect {} }
        viewModel.onQuery("r")
        advanceTimeBy(SearchViewModel.PAUSE_MS + 1)
        assertEquals(emptyList<String>(), search.asked)
        viewModel.onQuery("ru")
        viewModel.onQuery("run ")
        advanceTimeBy(SearchViewModel.PAUSE_MS + 1)
        advanceUntilIdle()
        assertEquals(listOf("run"), search.asked)
        assertEquals(listOf(Hashtag("run", 3)), viewModel.top.value.result?.hashtags)
    }

    @Test fun `a failed top search can be tried again`() = runTest(dispatcher) {
        search.answer = Outcome.Failure(AppError.Offline)
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.top.collect {} }
        viewModel.onQuery("run")
        advanceTimeBy(SearchViewModel.PAUSE_MS + 1)
        advanceUntilIdle()
        assertEquals(AppError.Offline, viewModel.top.value.error)
        search.answer = Outcome.Success(SearchTop(emptyList(), emptyList()))
        viewModel.retryTop()
        advanceUntilIdle()
        assertNull(viewModel.top.value.error)
        assertEquals(2, search.asked.size)
    }

    @Test fun `blank words aren't remembered, people and tags are`() = runTest(dispatcher) {
        val viewModel = viewModel()
        viewModel.remember(RecentSearch.Words("  "))
        viewModel.remember(RecentSearch.Tag("run"))
        val amina = User("1", "amina", "Amina", null, false)
        viewModel.remember(RecentSearch.Person(amina))
        advanceUntilIdle()
        assertEquals(listOf(RecentSearch.Person(amina), RecentSearch.Tag("run")), viewModel.recent.value)
        viewModel.forgetAll()
        advanceUntilIdle()
        assertEquals(emptyList<RecentSearch>(), viewModel.recent.value)
    }
}
