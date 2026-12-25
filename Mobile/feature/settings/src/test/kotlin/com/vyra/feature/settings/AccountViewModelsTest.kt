package com.vyra.feature.settings

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.CurrentLegalDocument
import com.vyra.core.data.DataExport
import com.vyra.core.data.DeviceDetails
import com.vyra.core.data.ExportStatus
import com.vyra.core.data.LegalStatus
import com.vyra.core.data.ProblemCategory
import com.vyra.core.data.ProblemReport
import com.vyra.core.data.SecurityEvent
import com.vyra.core.data.SettingsRepository
import com.vyra.core.data.SignedInDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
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
import java.time.Instant

private fun device(id: String, here: Boolean = false) =
    SignedInDevice(id, "Pixel", "android", "1.0", null, Instant.EPOCH, null, here)

internal class FakeSettings : SettingsRepository {
    var hasPassword = true
    var passwordError: AppError? = null
    var accepted: List<String>? = null
    var signedOut = mutableListOf<String>()
    var problem: Pair<ProblemCategory, String>? = null
    val terms = CurrentLegalDocument("t2", "Terms", "https://vyra.example/terms", "")

    override suspend fun devices() = Outcome.Success(listOf(device("here", here = true), device("other")))
    override suspend fun signOutDevice(id: String) = Outcome.Success(Unit).also { signedOut += id }
    override suspend fun signOutEverywhere() = Outcome.Success(Unit)
    override suspend fun hasPassword() = Outcome.Success(hasPassword)
    override suspend fun changePassword(current: String?, new: String): Outcome<Unit> =
        passwordError?.let { Outcome.Failure(it) } ?: Outcome.Success(Unit)
    override suspend fun deleteAccount(password: String) = Outcome.Success(Unit)
    override suspend fun latestExport() = Outcome.Success<DataExport?>(null)
    override suspend fun requestExport(password: String) =
        Outcome.Success(DataExport(ExportStatus.PREPARING, null, Instant.EPOCH, null, null))
    override suspend fun legal() = Outcome.Success(LegalStatus(pending = listOf(terms), current = listOf(terms)))
    override suspend fun acceptLegal(ids: List<String>) = Outcome.Success(Unit).also { accepted = ids }
    override suspend fun reportProblem(category: ProblemCategory, description: String, device: DeviceDetails) =
        Outcome.Success(Unit).also { problem = category to description }
    override fun securityEvents(): Flow<PagingData<SecurityEvent>> = emptyFlow()
    override fun problems(): Flow<PagingData<ProblemReport>> = emptyFlow()
}

@OptIn(ExperimentalCoroutinesApi::class)
class AccountViewModelsTest {
    private val settings = FakeSettings()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `a signed out device leaves the list`() {
        val viewModel = DevicesViewModel(settings)
        viewModel.signOut(device("other"))
        assertEquals(listOf("other"), settings.signedOut)
        assertEquals(listOf("here"), viewModel.state.value.devices?.map { it.id })
    }

    @Test fun `changing a password needs the current one, setting a first one doesn't`() {
        val viewModel = PasswordViewModel(settings)
        viewModel.onNew("new-pass-123")
        assertFalse(viewModel.state.value.canSave)
        viewModel.onCurrent("old")
        assertTrue(viewModel.state.value.canSave)

        settings.hasPassword = false
        val first = PasswordViewModel(settings)
        first.onNew("new-pass-123")
        assertTrue(first.state.value.canSave)
    }

    @Test fun `a wrong current password shows on its field`() {
        settings.passwordError = AppError.Api(400, "validation_error", "Invalid", fields = mapOf("current_password" to "Current password is incorrect."))
        val viewModel = PasswordViewModel(settings)
        viewModel.onCurrent("wrong")
        viewModel.onNew("new-pass-123")
        viewModel.save()
        val state = viewModel.state.value
        assertEquals("Current password is incorrect.", state.error.field("current_password"))
        assertNull(state.error.general("current_password", "new_password"))
        assertFalse(state.done)
    }

    @Test fun `an account without a password can't be deleted until it has one`() {
        settings.hasPassword = false
        val viewModel = DeleteAccountViewModel(settings)
        viewModel.onPassword("anything")
        assertFalse(viewModel.state.value.canDelete)
    }

    @Test fun `asking for a copy shows it being prepared and forgets the password`() {
        val viewModel = DataExportViewModel(settings)
        assertTrue(viewModel.state.value.loaded)
        viewModel.onPassword("pass")
        viewModel.request()
        assertEquals(ExportStatus.PREPARING, viewModel.state.value.latest?.status)
        assertEquals("", viewModel.state.value.password)
    }

    @Test fun `accepting new terms sends them and closes the prompt`() {
        val viewModel = LegalViewModel(settings)
        assertEquals(1, viewModel.state.value.pending.size)
        viewModel.accept()
        assertEquals(listOf("t2"), settings.accepted)
        assertTrue(viewModel.state.value.pending.isEmpty())
    }

    @Test fun `a problem needs a kind and a few words`() {
        val viewModel = ProblemViewModel(settings)
        viewModel.onDescription("Feed blank")
        assertFalse(viewModel.state.value.canSend)
        viewModel.onCategory(ProblemCategory.BUG)
        assertTrue(viewModel.state.value.canSend)
        viewModel.send(DeviceDetails("Pixel", "Android 17"))
        assertEquals(ProblemCategory.BUG to "Feed blank", settings.problem)
        assertTrue(viewModel.state.value.sent)
    }
}
