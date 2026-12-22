package com.vyra.feature.auth

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Appeal
import com.vyra.core.data.AppealStatus
import com.vyra.core.data.Decision
import com.vyra.core.data.DecisionKind
import com.vyra.core.data.ModerationRepository
import com.vyra.core.data.ReportReason
import com.vyra.core.data.ReportTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

private val suspension = Decision(
    "d1", DecisionKind.SUSPENSION, ReportTarget.USER, ReportReason.SPAM, "Too many links", "", null, false, Instant.EPOCH, null, true,
)

private class FakeModeration : ModerationRepository {
    var loaded: Outcome<Decision> = Outcome.Success(suspension)
    var answer: Outcome<Appeal> = Outcome.Success(Appeal(AppealStatus.WAITING, "Sorry", ""))
    val calls = mutableListOf<String>()
    override fun decisions() = flowOf(PagingData.empty<Decision>())
    override suspend fun appeal(decisionId: String, message: String) = answer
    override suspend fun suspension(token: String) = loaded.also { calls += "why $token" }
    override suspend fun appealSuspension(token: String, message: String) = answer.also { calls += "appeal $token $message" }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SuspendedViewModelTest {
    private val moderation = FakeModeration()
    private val pending = PendingAuth().apply { suspension = "secret" }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `it says why, and an appeal can be sent once`() {
        val model = SuspendedViewModel(moderation, pending)
        assertEquals(suspension, model.state.value.decision)
        model.send()
        model.onMessage("Sorry")
        model.send()
        assertEquals(listOf("why secret", "appeal secret Sorry"), moderation.calls)
        assertEquals(AppealStatus.WAITING, model.state.value.decision?.appeal?.status)
        assertEquals(false, model.state.value.decision?.canAppeal)
    }

    @Test fun `a failed appeal keeps what was written`() {
        val model = SuspendedViewModel(moderation, pending)
        moderation.answer = Outcome.Failure(AppError.Offline)
        model.onMessage("Sorry")
        model.send()
        assertEquals("Sorry", model.state.value.message)
        assertEquals(AppError.Offline, model.state.value.error)
        assertFalse(model.state.value.sending)
    }

    @Test fun `a suspension that ended, or an old page, asks to sign in again`() {
        moderation.loaded = Outcome.Failure(AppError.Api(404, "not_found", ""))
        assertTrue(SuspendedViewModel(moderation, pending).state.value.over)
    }
}
