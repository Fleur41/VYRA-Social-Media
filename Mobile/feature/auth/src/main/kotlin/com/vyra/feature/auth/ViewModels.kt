package com.vyra.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AuthRepository
import com.vyra.core.data.LegalDocument
import com.vyra.core.data.SignInResult
import com.vyra.core.data.SignUpDetails
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class WelcomeState(
    val showGoogle: Boolean = false,
    val loading: Boolean = false,
    val googleFailed: Boolean = false,
    val error: AppError? = null,
    val next: NextStep? = null,
)

@HiltViewModel
class WelcomeViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val pending: PendingAuth,
    private val google: GoogleSignIn,
) : ViewModel() {
    private val _state = MutableStateFlow(WelcomeState())
    val state: StateFlow<WelcomeState> = _state.asStateFlow()

    init {
        if (google.isConfigured) {
            viewModelScope.launch {
                // Offline just means no Google button: the other ways to sign in explain the problem.
                val available = auth.isGoogleAvailable()
                _state.update { it.copy(showGoogle = available == Outcome.Success(true)) }
            }
        }
    }

    fun onGoogleStarted() = _state.update { it.copy(loading = true, googleFailed = false, error = null) }

    fun onGoogleResult(result: GoogleResult) {
        when (result) {
            GoogleResult.Cancelled -> _state.update { it.copy(loading = false) }
            GoogleResult.Failed -> _state.update { it.copy(loading = false, googleFailed = true) }
            is GoogleResult.Success -> viewModelScope.launch {
                when (val outcome = auth.signInWithGoogle(result.credential)) {
                    is Outcome.Failure -> _state.update { it.copy(loading = false, error = outcome.error) }
                    is Outcome.Success -> {
                        val answer = outcome.data
                        if (answer is SignInResult.SignUpNeeded) {
                            pending.google = PendingAuth.GoogleSignUp(result.credential, answer)
                        }
                        _state.update { it.copy(loading = false, next = pending.stepFor(answer)) }
                    }
                }
            }
        }
    }

    /** The plain sign-up form must not inherit an abandoned Google sign-up. */
    fun onCreateAccount() = pending.clear()

    fun onNavigated() = _state.update { it.copy(next = null) }
}

data class SignInState(
    val login: String = "",
    val password: String = "",
    val loading: Boolean = false,
    val error: AppError? = null,
    val next: NextStep? = null,
) {
    val canSubmit get() = login.isNotBlank() && password.isNotEmpty() && !loading
}

@HiltViewModel
class SignInViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val pending: PendingAuth,
) : ViewModel() {
    private val _state = MutableStateFlow(SignInState())
    val state: StateFlow<SignInState> = _state.asStateFlow()

    fun onLogin(value: String) = _state.update { it.copy(login = value, error = null) }
    fun onPassword(value: String) = _state.update { it.copy(password = value, error = null) }
    fun onNavigated() = _state.update { it.copy(next = null) }

    fun submit() {
        val form = _state.value
        if (!form.canSubmit) return
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            when (val outcome = auth.signIn(form.login, form.password)) {
                is Outcome.Success -> _state.update { it.copy(loading = false, next = pending.stepFor(outcome.data)) }
                is Outcome.Failure -> _state.update { it.copy(loading = false, error = outcome.error) }
            }
        }
    }
}

data class TwoFactorState(
    val code: String = "",
    val loading: Boolean = false,
    val error: AppError? = null,
) {
    val canSubmit get() = code.isNotBlank() && !loading
}

@HiltViewModel
class TwoFactorViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val pending: PendingAuth,
) : ViewModel() {
    private val _state = MutableStateFlow(TwoFactorState())
    val state: StateFlow<TwoFactorState> = _state.asStateFlow()

    /** False when Android closed the app in between: the person has to sign in again. */
    val hasChallenge get() = pending.challenge != null

    fun onCode(value: String) = _state.update { it.copy(code = value, error = null) }

    fun submit() {
        val challenge = pending.challenge ?: return
        val form = _state.value
        if (!form.canSubmit) return
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            when (val outcome = auth.verifyTwoFactor(challenge, form.code)) {
                is Outcome.Success -> pending.clear()
                is Outcome.Failure -> _state.update { it.copy(loading = false, error = outcome.error) }
            }
        }
    }
}

data class SignUpState(
    /** Set when signing up with Google, which already proved the email. */
    val googleEmail: String? = null,
    val name: String = "",
    val username: String = "",
    val email: String = "",
    val password: String = "",
    val birthDate: LocalDate? = null,
    val acceptTerms: Boolean = false,
    val documents: List<LegalDocument> = emptyList(),
    val loading: Boolean = false,
    val error: AppError? = null,
) {
    val fieldErrors get() = (error as? AppError.Api)?.fields.orEmpty()
    val usernameInvalid get() = username.isNotEmpty() && !USERNAME.matches(username)
    val emailInvalid get() = email.isNotEmpty() && !EMAIL.matches(email.trim())

    val canSubmit: Boolean
        get() = USERNAME.matches(username) && birthDate != null && acceptTerms && !loading &&
            (googleEmail != null || (EMAIL.matches(email.trim()) && password.length >= MIN_PASSWORD))

    private companion object {
        // The server's rules; it has the final say.
        val USERNAME = Regex("""^(?!.*\.\.)(?!\.)(?!.*\.$)[a-z0-9._]{3,30}$""")
        val EMAIL = Regex("""^[^\s@]+@[^\s@]+\.[^\s@]+$""")
        const val MIN_PASSWORD = 8
    }
}

@HiltViewModel
class SignUpViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val pending: PendingAuth,
) : ViewModel() {
    private val google = pending.google
    private val _state = MutableStateFlow(
        SignUpState(
            googleEmail = google?.prefill?.email,
            name = google?.prefill?.displayName.orEmpty(),
            username = google?.prefill?.suggestedUsername.orEmpty(),
        ),
    )
    val state: StateFlow<SignUpState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val documents = auth.legalDocuments()
            if (documents is Outcome.Success) _state.update { it.copy(documents = documents.data) }
        }
    }

    fun onName(value: String) = _state.update { it.copy(name = value.take(50), error = it.error.without("display_name")) }
    fun onUsername(value: String) =
        _state.update { it.copy(username = value.trim().lowercase(), error = it.error.without("username")) }
    fun onEmail(value: String) = _state.update { it.copy(email = value, error = it.error.without("email")) }
    fun onPassword(value: String) = _state.update { it.copy(password = value, error = it.error.without("password")) }
    fun onBirthDate(value: LocalDate) =
        _state.update { it.copy(birthDate = value, error = it.error.without("birth_date")) }
    fun onAcceptTerms(value: Boolean) = _state.update { it.copy(acceptTerms = value) }

    fun submit() {
        val form = _state.value
        val birthDate = form.birthDate ?: return
        if (!form.canSubmit) return
        _state.update { it.copy(loading = true, error = null) }
        val details = SignUpDetails(form.username, form.name, birthDate, form.acceptTerms)
        viewModelScope.launch {
            val outcome = if (google != null) {
                auth.signInWithGoogle(google.credential, details)
            } else {
                auth.signUp(form.email, form.password, details)
            }
            when (outcome) {
                is Outcome.Success -> pending.clear()
                is Outcome.Failure -> _state.update { it.copy(loading = false, error = outcome.error) }
            }
        }
    }

    /** Typing in a field removes its error and keeps the others. */
    private fun AppError?.without(field: String): AppError? {
        if (this !is AppError.Api) return null
        val left = fields - field
        return if (left.isEmpty()) null else copy(fields = left)
    }
}

data class ResetState(
    val email: String = "",
    val loading: Boolean = false,
    val sentTo: String? = null,
    val error: AppError? = null,
) {
    val canSubmit get() = email.isNotBlank() && !loading
}

@HiltViewModel
class ResetViewModel @Inject constructor(private val auth: AuthRepository) : ViewModel() {
    private val _state = MutableStateFlow(ResetState())
    val state: StateFlow<ResetState> = _state.asStateFlow()

    fun onEmail(value: String) = _state.update { it.copy(email = value, error = null, sentTo = null) }

    fun submit() {
        val form = _state.value
        if (!form.canSubmit) return
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            when (val outcome = auth.requestPasswordReset(form.email)) {
                is Outcome.Success -> _state.update { it.copy(loading = false, sentTo = form.email.trim()) }
                is Outcome.Failure -> _state.update { it.copy(loading = false, error = outcome.error) }
            }
        }
    }
}

private fun PendingAuth.stepFor(result: SignInResult): NextStep? = when (result) {
    SignInResult.SignedIn -> {
        clear()
        null
    }
    is SignInResult.TwoFactorNeeded -> {
        challenge = result.challenge
        NextStep.TWO_FACTOR
    }
    is SignInResult.Suspended -> {
        suspension = result.token
        NextStep.SUSPENDED
    }
    is SignInResult.SignUpNeeded -> NextStep.SIGN_UP
}
