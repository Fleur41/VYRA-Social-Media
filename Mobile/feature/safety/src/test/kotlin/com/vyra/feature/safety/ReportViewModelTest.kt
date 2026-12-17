package com.vyra.feature.safety

import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.ReportReason
import com.vyra.core.data.ReportTarget
import com.vyra.core.data.SafetyRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
class ReportViewModelTest {
    private val sent = mutableListOf<String>()
    private var answer: Outcome<Unit> = Outcome.Success(Unit)

    private val safety = object : SafetyRepository {
        override suspend fun report(target: ReportTarget, id: String, reason: ReportReason, details: String) =
            answer.also { sent += "$target $id $reason $details" }
    }

    /** Only blocking is asked of it. */
    private val people = Proxy.newProxyInstance(PeopleRepository::class.java.classLoader, arrayOf(PeopleRepository::class.java)) { _, method, args ->
        if (method.name == "block") answer.also { sent += "block ${args[0]}" } else error(method.name)
    } as PeopleRepository

    private val model by lazy { ReportViewModel(ReportRoute(ReportTarget.POST, "p1", "ben"), safety, people) }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `going back to the reasons keeps what was typed`() {
        model.onReason(ReportReason.SPAM)
        model.onDetails("Same link everywhere")
        model.changeReason()
        assertNull(model.state.value.reason)
        model.onReason(ReportReason.SCAM)
        model.send()
        assertEquals(listOf("POST p1 SCAM Same link everywhere"), sent)
        assertTrue(model.state.value.sent)
        // Once sent, there is no going back to change it.
        model.changeReason()
        assertEquals(ReportReason.SCAM, model.state.value.reason)
    }

    @Test fun `a failed report stays on the details and says why, and blocking comes after`() {
        model.onReason(ReportReason.HATE)
        answer = Outcome.Failure(AppError.Offline)
        model.send()
        assertFalse(model.state.value.sent)
        assertEquals(AppError.Offline, model.state.value.error)
        answer = Outcome.Success(Unit)
        model.send()
        model.block()
        assertTrue(model.state.value.blocked)
        assertEquals("block ben", sent.last())
    }
}
