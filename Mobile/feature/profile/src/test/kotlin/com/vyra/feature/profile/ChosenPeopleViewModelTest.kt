package com.vyra.feature.profile

import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.PeopleList
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
class ChosenPeopleViewModelTest {
    private val calls = mutableListOf<String>()
    private val ben = User("2", "ben", "Ben", null, false)
    private val cleo = User("3", "cleo", "Cleo", null, false)
    private var loaded: Outcome<List<User>> = Outcome.Success(listOf(ben))
    private var answer: Outcome<Unit> = Outcome.Success(Unit)

    /** Only answers what the view model asks. */
    private val people = Proxy.newProxyInstance(PeopleRepository::class.java.classLoader, arrayOf(PeopleRepository::class.java)) { _, method, args ->
        when (method.name) {
            "everyone" -> loaded.also { calls += "load ${args[0]}" }
            "setCloseFriend" -> answer.also { calls += "friend ${args[0]} ${args[1]}" }
            "setStoryHidden" -> answer.also { calls += "hide ${args[0]} ${args[1]}" }
            else -> error(method.name)
        }
    } as PeopleRepository

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `someone added joins the close friends, and someone removed stays to undo it`() {
        val model = ChosenPeopleViewModel(PeopleList.CLOSE_FRIENDS, people, Me).apply { load() }
        assertEquals(setOf("2"), model.state.value.chosen)
        model.toggle(cleo)
        assertEquals(listOf(cleo, ben), model.state.value.shown)
        assertEquals(setOf("2", "3"), model.state.value.chosen)
        model.toggle(ben)
        assertEquals(listOf(cleo, ben), model.state.value.shown)
        assertEquals(setOf("3"), model.state.value.chosen)
        assertEquals(listOf("load CLOSE_FRIENDS", "friend cleo true", "friend ben false"), calls)
    }

    @Test fun `hiding the story uses its own list, and a failure changes nothing`() {
        val model = ChosenPeopleViewModel(PeopleList.STORY_HIDDEN, people, Me).apply { load() }
        answer = Outcome.Failure(AppError.Offline)
        model.toggle(cleo)
        assertEquals(listOf("load STORY_HIDDEN", "hide cleo true"), calls)
        assertEquals(AppError.Offline, model.state.value.error)
        assertEquals(setOf("2"), model.state.value.chosen)
        assertEquals(emptySet<String>(), model.state.value.busy)
    }

    @Test fun `coming back from a profile shows what changed there`() {
        val model = ChosenPeopleViewModel(PeopleList.STORY_HIDDEN, people, Me).apply { load() }
        loaded = Outcome.Success(listOf(cleo))
        model.load()
        assertEquals(listOf(cleo, ben), model.state.value.shown)
        assertEquals(setOf("3"), model.state.value.chosen)
    }

    @Test fun `nobody can be changed until the list has loaded`() {
        loaded = Outcome.Failure(AppError.Offline)
        val model = ChosenPeopleViewModel(PeopleList.CLOSE_FRIENDS, people, Me).apply { load() }
        assertEquals(AppError.Offline, model.state.value.loadError)
        model.toggle(ben)
        assertNull(model.state.value.shown)
        assertEquals(listOf("load CLOSE_FRIENDS"), calls)
        loaded = Outcome.Success(emptyList())
        model.load()
        assertEquals(emptyList<User>(), model.state.value.shown)
    }
}
