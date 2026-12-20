package com.vyra.feature.posts

import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.PostInsights
import com.vyra.core.data.PostRepository
import com.vyra.core.data.PostToolsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy

private inline fun <reified T> fake(crossinline answer: (String) -> Any?): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> answer(method.name) } as T

@OptIn(ExperimentalCoroutinesApi::class)
class InsightsViewModelTest {
    private val numbers = PostInsights(3, 1, 0, 0, 0, 0, 0, 0, 0, emptyList(), 0, 90)
    private var answer: Outcome<PostInsights> = Outcome.Success(numbers)
    private val model by lazy {
        InsightsViewModel(InsightsRoute("p1"), fake<PostRepository> { flowOf(null) }, fake<PostToolsRepository> { answer })
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `coming back brings new numbers, and a failure keeps the old ones`() {
        model.load()
        answer = Outcome.Success(numbers.copy(views = 4))
        model.load()
        assertEquals(4, model.state.value.insights?.views)
        answer = Outcome.Failure(AppError.Offline)
        model.load()
        assertEquals(4, model.state.value.insights?.views)
    }

    @Test fun `it can be tried again after a failure`() {
        answer = Outcome.Failure(AppError.Offline)
        model.load()
        assertEquals(InsightsState(error = AppError.Offline), model.state.value)
        answer = Outcome.Success(numbers)
        model.load()
        assertNull(model.state.value.error)
    }
}
