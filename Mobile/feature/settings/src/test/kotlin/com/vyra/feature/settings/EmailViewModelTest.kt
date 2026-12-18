package com.vyra.feature.settings

import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.EmailRepository
import com.vyra.core.data.EmailState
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

private class FakeEmails : EmailRepository {
    var saved = EmailState(ACCOUNT.email, isConfirmed = true, pending = null)
    var error: AppError? = null

    private fun <T> answer(value: () -> T): Outcome<T> = error?.let { Outcome.Failure(it) } ?: Outcome.Success(value())

    override suspend fun load() = answer { saved }
    override suspend fun change(email: String, password: String) = answer { saved.copy(pending = email.trim()).also { saved = it } }
    override suspend fun cancelChange() = answer { saved = saved.copy(pending = null) }
    override suspend fun resendChange() = answer { saved }
    override suspend fun sendConfirmation() = answer { }
}

@OptIn(ExperimentalCoroutinesApi::class)
class EmailViewModelTest {
    private val emails = FakeEmails()
    private val accounts = FakeAccounts(ACCOUNT)

    private fun viewModel() = EmailViewModel(emails, FakeSettings(), accounts).also { it.load() }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `a change waits for its link and can be cancelled`() {
        val viewModel = viewModel()
        viewModel.onEmail(" new@vyra.example ")
        assertFalse(viewModel.state.value.canChange)
        viewModel.onPassword("pass")
        viewModel.change()
        val state = viewModel.state.value
        assertEquals(ACCOUNT.email, state.current?.email)
        assertEquals("new@vyra.example", state.current?.pending)
        assertEquals("new@vyra.example", state.sentTo)
        assertEquals("", state.password)

        viewModel.cancelChange()
        assertNull(viewModel.state.value.current?.pending)
    }

    @Test fun `a refused address shows on its field and keeps the form`() {
        val viewModel = viewModel()
        viewModel.onEmail("taken@vyra.example")
        viewModel.onPassword("pass")
        emails.error = AppError.Api(400, "validation_error", "", fields = mapOf("email" to "An account with this email already exists."))
        viewModel.change()
        val state = viewModel.state.value
        assertEquals("An account with this email already exists.", state.error.field("email"))
        assertEquals("taken@vyra.example", state.email)
        assertTrue(state.canChange)
    }

    @Test fun `coming back after the link was opened updates the profile too`() {
        val viewModel = viewModel()
        assertEquals(0, accounts.refreshed)
        emails.saved = EmailState("new@vyra.example", isConfirmed = true, pending = null)
        viewModel.load()
        assertEquals("new@vyra.example", viewModel.state.value.current?.email)
        assertEquals(1, accounts.refreshed)
    }

    @Test fun `coming back offline keeps the page`() {
        val viewModel = viewModel()
        emails.error = AppError.Offline
        viewModel.load()
        assertTrue(viewModel.state.value.loaded)
        assertNull(viewModel.state.value.error)
    }
}
