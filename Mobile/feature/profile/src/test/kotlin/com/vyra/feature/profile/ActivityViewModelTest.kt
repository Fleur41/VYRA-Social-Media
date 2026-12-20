package com.vyra.feature.profile

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.CommentRepository
import com.vyra.core.data.MyComment
import com.vyra.core.data.PostRepository
import com.vyra.core.data.User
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
import java.time.Instant

private fun written(id: String) =
    MyComment(id, "p", null, "Hi", 0, 0, Instant.EPOCH, User("u", "amina", "Amina", null, false), null)

@OptIn(ExperimentalCoroutinesApi::class)
class ActivityViewModelTest {
    private val calls = mutableListOf<String>()
    private var answer: Outcome<Unit> = Outcome.Success(Unit)

    /** Lists are empty; everything else is written down as "name ids" and gets [answer]. */
    private inline fun <reified T> fake(): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
        if (method.name in setOf("liked", "watched", "notInterested", "mine")) {
            flowOf(PagingData.empty<Any>())
        } else {
            val ids = (args?.first() as? List<*>).orEmpty().map { (it as? MyComment)?.id ?: it }
            calls += "${method.name} $ids"
            answer
        }
    } as T

    private lateinit var model: ActivityViewModel

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        model = ActivityViewModel(fake<PostRepository>(), fake<CommentRepository>())
    }

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `only what's still ticked is cleaned up, then selecting ends`() {
        model.startSelecting()
        listOf("a", "b", "a").forEach(model::toggle)
        model.cleanUp(ActivityTab.LIKES)
        assertEquals(listOf("unlikeAll [b]"), calls)
        assertNull(model.state.value.selected)
    }

    @Test fun `comments go with what's known about them`() {
        model.startSelecting()
        listOf(written("a"), written("b"), written("a")).forEach(model::toggle)
        model.cleanUp(ActivityTab.COMMENTS)
        assertEquals(listOf("deleteMine [b]"), calls)
    }

    @Test fun `a failure keeps what's ticked`() {
        answer = Outcome.Failure(AppError.Offline)
        model.startSelecting()
        model.toggle("a")
        model.cleanUp(ActivityTab.NOT_INTERESTED)
        assertEquals(ActivityState(selected = setOf("a"), error = AppError.Offline), model.state.value)
    }

    @Test fun `nothing ticked does nothing, but the Watched list clears as a whole`() {
        model.startSelecting()
        model.cleanUp(ActivityTab.LIKES)
        model.stopSelecting()
        model.toggle("a")
        model.cleanUp(ActivityTab.WATCHED)
        assertEquals(listOf("clearWatched []"), calls)
    }
}
