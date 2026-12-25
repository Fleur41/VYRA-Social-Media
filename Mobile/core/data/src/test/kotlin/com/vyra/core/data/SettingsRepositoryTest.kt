package com.vyra.core.data

import com.squareup.moshi.Moshi
import com.vyra.core.common.AppConfig
import com.vyra.core.common.Outcome
import com.vyra.core.common.TokenStore
import com.vyra.core.common.Tokens
import com.vyra.core.network.AcceptLegalDto
import com.vyra.core.network.AccountDeleteDto
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.CurrentLegalDocumentDto
import com.vyra.core.network.DataExportDto
import com.vyra.core.network.ExportRequestDto
import com.vyra.core.network.LegalStatusDto
import com.vyra.core.network.LoginSessionDto
import com.vyra.core.network.NewProblemDto
import com.vyra.core.network.PageDto
import com.vyra.core.network.PasswordChangeDto
import com.vyra.core.network.PasswordStateDto
import com.vyra.core.network.ProblemDto
import com.vyra.core.network.SecurityEventDto
import com.vyra.core.network.SettingsApi
import com.vyra.core.network.TokensDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun session(id: String, current: Boolean) =
    LoginSessionDto(id, "Pixel 9", "android", "1.0", "10.0.0.1", "2026-12-01T09:00:00Z", "2026-12-10T09:00:00Z", current)

private fun document(id: String) = CurrentLegalDocumentDto(id, "terms", "Terms of Service", "https://vyra.example/terms", "Shorter")

private fun exportDto(status: String) =
    DataExportDto("e1", status, 2048, "2026-12-10T09:00:00Z", "2026-12-17T09:00:00Z", "http://localhost/api/v1/exports/t/".takeIf { status == "ready" })

private class FakeSettingsApi : SettingsApi {
    var acceptanceRequired = true
    var changed: PasswordChangeDto? = null
    var problem: NewProblemDto? = null
    var export: Response<DataExportDto> = Response.success(204, null as DataExportDto?)

    override suspend fun sessions() = listOf(session("other", current = false), session("here", current = true))
    override suspend fun endSession(id: String) = Unit
    override suspend fun securityEvents(path: String) = PageDto<SecurityEventDto>(null, emptyList())
    override suspend fun logoutAll() = Unit
    override suspend fun passwordState() = PasswordStateDto(hasPassword = true)
    override suspend fun changePassword(body: PasswordChangeDto) = TokensDto("new-access", "new-refresh").also { changed = body }
    override suspend fun deleteAccount(body: AccountDeleteDto) = Unit
    override suspend fun latestExport() = export
    override suspend fun requestExport(body: ExportRequestDto) = exportDto("pending")
    override suspend fun legal() = LegalStatusDto(acceptanceRequired, listOf(document("t2")), listOf(document("t2"), document("p1")))
    override suspend fun acceptLegal(body: AcceptLegalDto) = Unit
    override suspend fun reportProblem(body: NewProblemDto) =
        ProblemDto("p", body.category, body.description, "open", "", "2026-12-10T09:00:00Z").also { problem = body }
    override suspend fun problems(path: String) = PageDto<ProblemDto>(null, emptyList())
}

internal class FakeTokens : TokenStore {
    override val tokens = MutableStateFlow<Tokens?>(Tokens("a", "r"))
    override suspend fun current() = tokens.value
    override suspend fun save(tokens: Tokens) {
        this.tokens.value = tokens
    }
    override suspend fun replace(old: Tokens, new: Tokens) = (tokens.value == old).also { if (it) tokens.value = new }
    override suspend fun clearIf(old: Tokens) = clear()
    override suspend fun clear() {
        tokens.value = null
    }
}

private class FakeAuth : AuthRepository {
    var cleared = false
    override val isSignedIn = flowOf(true)
    override suspend fun signIn(login: String, password: String) = error("unused")
    override suspend fun verifyTwoFactor(challenge: String, code: String) = error("unused")
    override suspend fun signInWithGoogle(credential: GoogleCredential, details: SignUpDetails?) = error("unused")
    override suspend fun signUp(email: String, password: String, details: SignUpDetails) = error("unused")
    override suspend fun requestPasswordReset(email: String) = error("unused")
    override suspend fun setNewPassword(uid: String, token: String, password: String) = error("unused")
    override suspend fun confirmEmail(token: String) = error("unused")
    override suspend fun isGoogleAvailable() = error("unused")
    override suspend fun legalDocuments() = error("unused")
    override suspend fun signOut() = Unit
    override suspend fun clearLocalData() {
        cleared = true
    }
}

class SettingsRepositoryTest {
    private val api = FakeSettingsApi()
    private val tokens = FakeTokens()
    private val auth = FakeAuth()
    private val repository = DefaultSettingsRepository(
        api,
        ApiCaller(Moshi.Builder().build()),
        tokens,
        auth,
        AppConfig("http://localhost/", "1.2.3", "", logNetwork = false),
    )

    @Test fun `this device comes first`() = runTest {
        val devices = (repository.devices() as Outcome.Success).data
        assertEquals(listOf("here", "other"), devices.map { it.id })
        assertTrue(devices.first().isThisDevice)
    }

    @Test fun `a new password keeps this device signed in with the new tokens`() = runTest {
        repository.changePassword("old-pass", "new-pass-123")
        assertEquals(Tokens("new-access", "new-refresh"), tokens.tokens.value)
        assertEquals("old-pass", api.changed?.currentPassword)
    }

    @Test fun `a first password sends no current one`() = runTest {
        repository.changePassword(null, "new-pass-123")
        assertNull(api.changed?.currentPassword)
    }

    @Test fun `signing out everywhere or deleting ends the session here`() = runTest {
        repository.signOutEverywhere()
        assertNull(tokens.tokens.value)
        assertTrue(auth.cleared)

        tokens.save(Tokens("a", "r"))
        auth.cleared = false
        repository.deleteAccount("pass")
        assertNull(tokens.tokens.value)
        assertTrue(auth.cleared)
    }

    @Test fun `no copy yet, one being prepared, one ready`() = runTest {
        assertNull((repository.latestExport() as Outcome.Success).data)
        assertEquals(ExportStatus.PREPARING, (repository.requestExport("pass") as Outcome.Success).data.status)

        api.export = Response.success(exportDto("ready"))
        val ready = (repository.latestExport() as Outcome.Success).data!!
        assertEquals(ExportStatus.READY, ready.status)
        assertEquals("http://localhost/api/v1/exports/t/", ready.downloadUrl)
    }

    @Test fun `a failed check for the copy is an error, not "no copy"`() = runTest {
        api.export = Response.error(500, "{}".toResponseBody())
        assertTrue(repository.latestExport() is Outcome.Failure)
    }

    @Test fun `only terms the server asks for are waiting`() = runTest {
        val status = (repository.legal() as Outcome.Success).data
        assertEquals(listOf("t2"), status.pending.map { it.id })
        assertEquals(2, status.current.size)

        api.acceptanceRequired = false
        assertTrue((repository.legal() as Outcome.Success).data.pending.isEmpty())
    }

    @Test fun `a problem carries the app version and device`() = runTest {
        repository.reportProblem(ProblemCategory.BUG, "  The feed is blank  ", DeviceDetails("Pixel 9", "Android 17"))
        val sent = api.problem!!
        assertEquals("bug", sent.category)
        assertEquals("The feed is blank", sent.description)
        assertEquals("1.2.3", sent.appVersion)
        assertEquals("Pixel 9", sent.deviceModel)
        assertFalse(sent.osVersion.isBlank())
    }
}
