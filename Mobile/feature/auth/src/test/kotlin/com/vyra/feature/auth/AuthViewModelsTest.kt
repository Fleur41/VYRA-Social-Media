package com.vyra.feature.auth

import com.vyra.core.common.AppConfig
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AuthRepository
import com.vyra.core.data.GoogleCredential
import com.vyra.core.data.LegalDocument
import com.vyra.core.data.SignInResult
import com.vyra.core.data.SignUpDetails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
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
import java.time.LocalDate

private class FakeAuth : AuthRepository {
    var answer: Outcome<SignInResult> = Outcome.Success(SignInResult.SignedIn)
    var googleAvailable: Outcome<Boolean> = Outcome.Success(true)
    var googleDetails: SignUpDetails? = null
    var signedUpEmail: String? = null

    override val isSignedIn = flowOf(false)
    override suspend fun signIn(login: String, password: String) = answer
    override suspend fun verifyTwoFactor(challenge: String, code: String) = answer
    override suspend fun signInWithGoogle(credential: GoogleCredential, details: SignUpDetails?) =
        answer.also { googleDetails = details }
    override suspend fun signUp(email: String, password: String, details: SignUpDetails) =
        answer.also { signedUpEmail = email }
    override suspend fun requestPasswordReset(email: String) = Outcome.Success(Unit)
    override suspend fun setNewPassword(uid: String, token: String, password: String) = Outcome.Success(Unit)
    override suspend fun confirmEmail(token: String) = Outcome.Success(Unit)
    override suspend fun isGoogleAvailable() = googleAvailable
    override suspend fun legalDocuments() = Outcome.Success(emptyList<LegalDocument>())
    override suspend fun signOut() = Unit
    override suspend fun clearLocalData() = Unit
}

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelsTest {
    private val auth = FakeAuth()
    private val pending = PendingAuth()
    private val credential = GoogleCredential("token", "nonce")
    private val needsSignUp = SignInResult.SignUpNeeded("amina", "Amina", "amina@example.com")

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private fun welcome(clientId: String = "client") =
        WelcomeViewModel(auth, pending, GoogleSignIn(AppConfig("http://localhost/", "1", clientId, false)))

    @Test fun `a wrong password shows the server's message and allows another try`() {
        val error = AppError.Api(400, "validation_error", "Invalid login or password.")
        auth.answer = Outcome.Failure(error)
        val model = SignInViewModel(auth, pending)
        model.onLogin("amina")
        model.onPassword("wrong")
        model.submit()
        assertEquals(error, model.state.value.error)
        assertTrue(model.state.value.canSubmit)
        model.onPassword("better")
        assertNull(model.state.value.error)
    }

    @Test fun `a suspended account goes to its own screen, without the password`() {
        auth.answer = Outcome.Success(SignInResult.Suspended("secret"))
        val model = SignInViewModel(auth, pending)
        model.onLogin("amina")
        model.onPassword("right")
        model.submit()
        assertEquals(NextStep.SUSPENDED, model.state.value.next)
        assertEquals("secret", pending.suspension)
    }

    @Test fun `two-factor keeps the challenge for the next screen`() {
        auth.answer = Outcome.Success(SignInResult.TwoFactorNeeded("abc"))
        val model = SignInViewModel(auth, pending)
        model.onLogin("amina")
        model.onPassword("secret")
        model.submit()
        assertEquals(NextStep.TWO_FACTOR, model.state.value.next)
        assertEquals("abc", pending.challenge)
    }

    @Test fun `the Google button needs both the app and the server to be set up`() {
        assertTrue(welcome().state.value.showGoogle)
        assertFalse(welcome(clientId = "").state.value.showGoogle)
        auth.googleAvailable = Outcome.Failure(AppError.Offline)
        assertFalse(welcome().state.value.showGoogle)
    }

    @Test fun `a new Google person finishes sign-up with the same credential`() {
        auth.answer = Outcome.Success(needsSignUp)
        val welcome = welcome()
        welcome.onGoogleResult(GoogleResult.Success(credential))
        assertEquals(NextStep.SIGN_UP, welcome.state.value.next)

        auth.answer = Outcome.Success(SignInResult.SignedIn)
        val signUp = SignUpViewModel(auth, pending)
        assertEquals("amina", signUp.state.value.username)
        assertFalse(signUp.state.value.canSubmit)
        signUp.onBirthDate(LocalDate.of(2000, 2, 29))
        signUp.onAcceptTerms(true)
        signUp.submit()
        assertEquals(SignUpDetails("amina", "Amina", LocalDate.of(2000, 2, 29), true), auth.googleDetails)
        assertNull(pending.google)
    }

    @Test fun `choosing create account drops an abandoned Google sign-up`() {
        pending.google = PendingAuth.GoogleSignUp(credential, needsSignUp)
        welcome().onCreateAccount()
        assertNull(SignUpViewModel(auth, pending).state.value.googleEmail)
    }

    @Test fun `sign-up needs every field, a valid username and the terms`() {
        val model = SignUpViewModel(auth, pending)
        model.onUsername("Amina.W")
        model.onEmail("amina@example.com")
        model.onPassword("long-enough")
        model.onBirthDate(LocalDate.of(2000, 1, 1))
        assertFalse(model.state.value.canSubmit)
        model.onAcceptTerms(true)
        assertTrue(model.state.value.canSubmit)
        assertEquals("amina.w", model.state.value.username)
        listOf("ab", ".amina", "amina.", "a..b", "amina w!").forEach {
            model.onUsername(it)
            assertFalse(it, model.state.value.canSubmit)
        }
    }

    @Test fun `typing in a field clears only its own error`() {
        auth.answer = Outcome.Failure(
            AppError.Api(400, "validation_error", "", mapOf("username" to "Taken.", "email" to "Used.")),
        )
        val model = SignUpViewModel(auth, pending)
        model.onUsername("amina")
        model.onEmail("amina@example.com")
        model.onPassword("long-enough")
        model.onBirthDate(LocalDate.of(2000, 1, 1))
        model.onAcceptTerms(true)
        model.submit()
        model.onUsername("amina2")
        assertEquals(mapOf("email" to "Used."), model.state.value.fieldErrors)
    }

    @Test fun `email links are recognised only when complete`() {
        fun parse(host: String, path: String, vararg query: Pair<String, String>) =
            AuthLink.parse(host, path, query.toMap()::get)
        assertEquals(
            AuthLink.ResetPassword("u", "t"),
            parse("auth", "/reset-password", "uid" to "u", "token" to "t"),
        )
        assertEquals(AuthLink.ConfirmEmail("t"), parse("auth", "/verify-email", "token" to "t"))
        assertNull(parse("auth", "/reset-password", "token" to "t"))
        assertNull(parse("auth", "/verify-email"))
        assertNull(parse("evil", "/verify-email", "token" to "t"))
    }
}
