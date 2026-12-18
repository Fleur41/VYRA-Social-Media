package com.vyra.feature.settings

import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.TwoFactorRepository
import com.vyra.core.data.TwoFactorSetup
import com.vyra.core.data.TwoFactorStatus
import kotlinx.coroutines.CompletableDeferred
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

private class FakeTwoFactor(var enabled: Boolean = false) : TwoFactorRepository {
    var error: AppError? = null
    var gate: CompletableDeferred<Unit>? = null

    private suspend fun <T> answer(value: T): Outcome<T> {
        gate?.await()
        return error?.let { Outcome.Failure(it) } ?: Outcome.Success(value)
    }

    override suspend fun status() = answer(TwoFactorStatus(enabled, required = false, recoveryCodesLeft = if (enabled) 3 else 0))
    override suspend fun setUp(password: String) = answer(TwoFactorSetup("ABCDEFGH", "otpauth://totp/VYRA"))
    override suspend fun confirm(code: String) = answer(listOf("one", "two"))
    override suspend fun turnOff(password: String, code: String) = answer(Unit)
    override suspend fun newRecoveryCodes(code: String) = answer(listOf("three", "four"))
}

@OptIn(ExperimentalCoroutinesApi::class)
class TwoFactorSettingsViewModelTest {
    private val twoFactor = FakeTwoFactor()
    private val wrongCode = AppError.Api(400, "invalid_code", "That code isn't right.")

    private fun viewModel() = TwoFactorSettingsViewModel(twoFactor, FakeSettings())

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `turning it on goes from password to key to recovery codes`() {
        val viewModel = viewModel()
        viewModel.open(TwoFactorStep.PASSWORD)
        assertFalse(viewModel.state.value.canContinue)
        viewModel.onPassword("pass")
        viewModel.submit()
        assertEquals(TwoFactorStep.KEY, viewModel.state.value.step)
        assertEquals("ABCDEFGH", viewModel.state.value.setup?.key)
        assertEquals("", viewModel.state.value.password)

        viewModel.onCode("123456")
        viewModel.submit()
        assertEquals(TwoFactorStep.CODES, viewModel.state.value.step)
        assertEquals(listOf("one", "two"), viewModel.state.value.recoveryCodes)
        assertNull(viewModel.state.value.setup)

        viewModel.close()
        val state = viewModel.state.value
        assertEquals(TwoFactorStatus(enabled = true, required = false, recoveryCodesLeft = 2), state.status)
        assertTrue(state.recoveryCodes.isEmpty())
    }

    @Test fun `a wrong code shows on its field and keeps the key`() {
        val viewModel = viewModel()
        viewModel.open(TwoFactorStep.PASSWORD)
        viewModel.onPassword("pass")
        viewModel.submit()
        twoFactor.error = wrongCode
        viewModel.onCode("000000")
        viewModel.submit()
        val state = viewModel.state.value
        assertEquals(TwoFactorStep.KEY, state.step)
        assertEquals("That code isn't right.", state.codeError)
        assertNull(state.pageError)
        assertEquals("ABCDEFGH", state.setup?.key)
        assertFalse(state.working)
    }

    @Test fun `going back while the server answers doesn't lose the recovery codes`() {
        val viewModel = viewModel()
        viewModel.open(TwoFactorStep.KEY)
        viewModel.onCode("123456")
        val gate = CompletableDeferred<Unit>()
        twoFactor.gate = gate
        viewModel.submit()
        viewModel.close()
        gate.complete(Unit)
        assertEquals(TwoFactorStep.CODES, viewModel.state.value.step)
        assertEquals(listOf("one", "two"), viewModel.state.value.recoveryCodes)
    }

    @Test fun `new codes replace the old count`() {
        twoFactor.enabled = true
        val viewModel = viewModel()
        assertEquals(3, viewModel.state.value.status?.recoveryCodesLeft)
        viewModel.open(TwoFactorStep.NEW_CODES)
        viewModel.onCode("123456")
        viewModel.submit()
        assertEquals(listOf("three", "four"), viewModel.state.value.recoveryCodes)
        assertEquals(2, viewModel.state.value.status?.recoveryCodesLeft)
    }

    @Test fun `turning it off needs the password and a code`() {
        twoFactor.enabled = true
        val viewModel = viewModel()
        viewModel.open(TwoFactorStep.TURN_OFF)
        viewModel.onPassword("pass")
        assertFalse(viewModel.state.value.canContinue)
        viewModel.onCode("123456")
        viewModel.submit()
        assertEquals(TwoFactorStep.STATUS, viewModel.state.value.step)
        assertEquals(false, viewModel.state.value.status?.enabled)
    }
}
