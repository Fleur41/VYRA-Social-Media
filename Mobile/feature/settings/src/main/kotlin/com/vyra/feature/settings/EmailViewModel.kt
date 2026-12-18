package com.vyra.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.EmailRepository
import com.vyra.core.data.EmailState
import com.vyra.core.data.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data object EmailRoute

data class EmailPageState(
    val current: EmailState? = null,
    /** The server checks with a password, which accounts made with Google don't have until they set one. */
    val hasPassword: Boolean? = null,
    val email: String = "",
    val password: String = "",
    val working: Boolean = false,
    /** The address a link was just sent to, to say so. */
    val sentTo: String? = null,
    val error: AppError? = null,
) {
    val loaded get() = current != null && hasPassword != null
    val canChange get() = !working && email.trim().let { '@' in it && !it.endsWith('@') } && password.isNotEmpty()
}

@HiltViewModel
class EmailViewModel @Inject constructor(
    private val emails: EmailRepository,
    private val settings: SettingsRepository,
    private val accounts: AccountRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(EmailPageState())
    val state: StateFlow<EmailPageState> = _state.asStateFlow()

    /** Also when coming back to the page: the link may have been opened meanwhile. */
    fun load() {
        _state.update { it.copy(error = null) }
        viewModelScope.launch {
            val hasPassword = _state.value.hasPassword?.let { Outcome.Success(it) } ?: settings.hasPassword()
            val current = emails.load()
            _state.update {
                when {
                    // What's on the page stays when it can't be checked again.
                    current is Outcome.Failure -> if (it.loaded) it else it.copy(error = current.error)
                    hasPassword is Outcome.Failure -> it.copy(error = hasPassword.error)
                    else -> it.copy(current = (current as Outcome.Success).data, hasPassword = (hasPassword as Outcome.Success).data)
                }
            }
            // The profile kept on this phone still has the old address.
            val address = (current as? Outcome.Success)?.data ?: return@launch
            val kept = accounts.account.first() ?: return@launch
            if (kept.email != address.email || kept.emailVerified != address.isConfirmed) accounts.refresh()
        }
    }

    fun onEmail(value: String) = _state.update { it.copy(email = value, error = null) }

    fun onPassword(value: String) = _state.update { it.copy(password = value, error = null) }

    fun change() {
        val form = _state.value
        if (!form.canChange) return
        run({ emails.change(form.email, form.password) }) { it.copy(email = "", password = "", sentTo = form.email.trim()).with(this) }
    }

    fun resend() = run({ emails.resendChange() }) { it.copy(sentTo = pending).with(this) }

    fun cancelChange() = run({ emails.cancelChange() }) { it.copy(current = it.current?.copy(pending = null)) }

    fun sendConfirmation() = run({ emails.sendConfirmation() }) { it.copy(sentTo = it.current?.email) }

    fun onSentShown() = _state.update { it.copy(sentTo = null) }

    fun dismissError() = _state.update { it.copy(error = null) }

    private fun EmailPageState.with(state: EmailState) = copy(current = state)

    private fun <T> run(request: suspend () -> Outcome<T>, next: T.(EmailPageState) -> EmailPageState) {
        if (_state.value.working) return
        _state.update { it.copy(working = true, error = null) }
        viewModelScope.launch {
            val result = request()
            _state.update {
                when (result) {
                    is Outcome.Success -> result.data.next(it).copy(working = false)
                    is Outcome.Failure -> it.copy(working = false, error = result.error)
                }
            }
        }
    }
}
