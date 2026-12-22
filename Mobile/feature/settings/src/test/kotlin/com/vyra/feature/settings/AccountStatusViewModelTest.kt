package com.vyra.feature.settings

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Appeal
import com.vyra.core.data.AppealStatus
import com.vyra.core.data.Decision
import com.vyra.core.data.ModerationRepository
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

@OptIn(ExperimentalCoroutinesApi::class)
class AccountStatusViewModelTest {
    private val waiting = Appeal(AppealStatus.WAITING, "It was a joke", "")
    private var answer: Outcome<Appeal> = Outcome.Success(waiting)
    private val moderation = object : ModerationRepository {
        override fun decisions() = flowOf(PagingData.empty<Decision>())
        override suspend fun appeal(decisionId: String, message: String) = answer
        override suspend fun suspension(token: String) = error("not signed in")
        override suspend fun appealSuspension(token: String, message: String) = error("not signed in")
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `an appeal shows on its decision once sent, and a failure keeps the text`() {
        val model = AccountStatusViewModel(moderation)
        model.startAppeal("d1")
        model.onMessage("It was a joke")
        answer = Outcome.Failure(AppError.Offline)
        model.send()
        assertEquals("It was a joke", model.state.value.message)
        assertEquals(AppError.Offline, model.state.value.error)
        answer = Outcome.Success(waiting)
        model.send()
        assertEquals(mapOf("d1" to waiting), model.state.value.sent)
        assertNull(model.state.value.appealing)
    }

    @Test fun `appealing another decision starts empty`() {
        val model = AccountStatusViewModel(moderation)
        model.startAppeal("d1")
        model.onMessage("Text for the first")
        model.startAppeal("d2")
        assertEquals("", model.state.value.message)
    }
}
