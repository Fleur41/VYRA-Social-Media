package com.vyra.feature.settings

import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.ScreenTime
import com.vyra.core.data.ScreenTimeRepository
import com.vyra.core.data.TimeLimits
import com.vyra.core.data.TimeReminder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

private class FakeScreenTime : ScreenTimeRepository {
    var error: AppError? = null
    var saved = TimeLimits(60, 20)
    var gate: CompletableDeferred<Unit>? = null
    val sent = mutableListOf<TimeLimits>()
    override val reminder = MutableStateFlow<TimeReminder?>(null)
    override suspend fun count() = Unit
    override suspend fun dismiss() = Unit
    override suspend fun load(): Outcome<ScreenTime> {
        val answer = ScreenTime(emptyList(), 0, saved)
        gate?.await()
        return error?.let { Outcome.Failure(it) } ?: Outcome.Success(answer)
    }
    override suspend fun setLimits(limits: TimeLimits): Outcome<TimeLimits> {
        sent += limits
        return error?.let { Outcome.Failure(it) } ?: Outcome.Success(limits)
    }
    override suspend fun clear() = Unit
}

@OptIn(ExperimentalCoroutinesApi::class)
class TimeSpentViewModelTest {
    private val screenTime = FakeScreenTime()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `turning one limit off keeps the other`() {
        val viewModel = TimeSpentViewModel(screenTime).apply { load() }
        viewModel.setDailyLimit(null)
        assertEquals(listOf(TimeLimits(null, 20)), screenTime.sent)
        assertEquals(TimeLimits(null, 20), viewModel.state.value.time?.limits)
    }

    @Test fun `a limit that can't be saved goes back`() {
        val viewModel = TimeSpentViewModel(screenTime).apply { load() }
        screenTime.error = AppError.Offline
        viewModel.setBreaks(30)
        assertEquals(TimeLimits(60, 20), viewModel.state.value.time?.limits)
        assertEquals(AppError.Offline, viewModel.state.value.error)
    }

    @Test fun `coming back shows limits changed on another device`() {
        val viewModel = TimeSpentViewModel(screenTime).apply { load() }
        screenTime.saved = TimeLimits(15, null)
        viewModel.load()
        assertEquals(TimeLimits(15, null), viewModel.state.value.time?.limits)
    }

    @Test fun `an answer from before a limit was chosen doesn't undo it`() {
        val viewModel = TimeSpentViewModel(screenTime).apply { load() }
        val gate = CompletableDeferred<Unit>().also { screenTime.gate = it }
        viewModel.load()
        viewModel.setDailyLimit(30)
        gate.complete(Unit)
        assertEquals(TimeLimits(30, 20), viewModel.state.value.time?.limits)
    }

    @Test fun `it can be loaded again after a failure`() {
        screenTime.error = AppError.Offline
        val viewModel = TimeSpentViewModel(screenTime).apply { load() }
        assertNull(viewModel.state.value.time)
        screenTime.error = null
        viewModel.load()
        assertEquals(TimeLimits(60, 20), viewModel.state.value.time?.limits)
        assertNull(viewModel.state.value.error)
    }
}
