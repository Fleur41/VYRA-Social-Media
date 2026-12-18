package com.vyra.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.SettingsRepository
import com.vyra.core.data.TwoFactorRepository
import com.vyra.core.data.TwoFactorSetup
import com.vyra.core.data.TwoFactorStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data object TwoFactorSettingsRoute

enum class TwoFactorStep {
    /** Whether it's on, and what can be done about it. */
    STATUS,

    /** Turning it on: the password, then the key and the first code, then the recovery codes. */
    PASSWORD,
    KEY,
    CODES,

    NEW_CODES,
    TURN_OFF,
}

/** Keys and codes live only here: never saved on the phone, and gone once the page closes. */
data class TwoFactorSettingsState(
    val status: TwoFactorStatus? = null,
    /** The server checks with a password, which accounts made with Google don't have until they set one. */
    val hasPassword: Boolean? = null,
    val step: TwoFactorStep = TwoFactorStep.STATUS,
    val setup: TwoFactorSetup? = null,
    val recoveryCodes: List<String> = emptyList(),
    val password: String = "",
    val code: String = "",
    val working: Boolean = false,
    val error: AppError? = null,
) {
    val loaded get() = status != null && hasPassword != null

    /** The server refuses a wrong code with an error of its own rather than one about a field. */
    val codeError: String? get() = error.field("code") ?: (error as? AppError.Api)?.takeIf { it.code == "invalid_code" }?.message

    /** What isn't about a field on the page. */
    val pageError: AppError? get() = error.general("password", "code").takeIf { codeError == null }

    val canContinue: Boolean
        get() = !working && when (step) {
            TwoFactorStep.PASSWORD -> password.isNotEmpty()
            TwoFactorStep.KEY, TwoFactorStep.NEW_CODES -> code.isNotBlank()
            TwoFactorStep.TURN_OFF -> password.isNotEmpty() && code.isNotBlank()
            TwoFactorStep.STATUS, TwoFactorStep.CODES -> true
        }
}

@HiltViewModel
class TwoFactorSettingsViewModel @Inject constructor(
    private val twoFactor: TwoFactorRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(TwoFactorSettingsState())
    val state: StateFlow<TwoFactorSettingsState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(error = null) }
        viewModelScope.launch {
            val hasPassword = settings.hasPassword()
            val status = twoFactor.status()
            _state.update {
                when {
                    hasPassword is Outcome.Failure -> it.copy(error = hasPassword.error)
                    status is Outcome.Failure -> it.copy(error = status.error)
                    else -> it.copy(
                        hasPassword = (hasPassword as Outcome.Success).data,
                        status = (status as Outcome.Success).data,
                    )
                }
            }
        }
    }

    fun onPassword(value: String) = _state.update { it.copy(password = value, error = null) }

    fun onCode(value: String) = _state.update { it.copy(code = value, error = null) }

    fun open(step: TwoFactorStep) = _state.update { it.atStep(step) }

    /** Back to whether it's on, forgetting what was typed. Not while the server is answering, or its codes could be missed. */
    fun close() = _state.update { if (it.working) it else it.atStep(TwoFactorStep.STATUS) }

    fun dismissError() = _state.update { it.copy(error = null) }

    fun submit() {
        val form = _state.value
        if (!form.canContinue) return
        when (form.step) {
            TwoFactorStep.PASSWORD -> run({ twoFactor.setUp(form.password) }) { atStep(TwoFactorStep.KEY).copy(setup = it) }
            TwoFactorStep.KEY -> run({ twoFactor.confirm(form.code) }) { withCodes(it) }
            TwoFactorStep.NEW_CODES -> run({ twoFactor.newRecoveryCodes(form.code) }) { withCodes(it) }
            TwoFactorStep.TURN_OFF -> run({ twoFactor.turnOff(form.password, form.code) }) {
                atStep(TwoFactorStep.STATUS).copy(status = status?.copy(enabled = false, recoveryCodesLeft = 0))
            }
            TwoFactorStep.STATUS, TwoFactorStep.CODES -> Unit
        }
    }

    private fun <T> run(request: suspend () -> Outcome<T>, next: TwoFactorSettingsState.(T) -> TwoFactorSettingsState) {
        _state.update { it.copy(working = true, error = null) }
        viewModelScope.launch {
            val result = request()
            _state.update {
                when (result) {
                    is Outcome.Success -> it.next(result.data)
                    is Outcome.Failure -> it.copy(working = false, error = result.error)
                }
            }
        }
    }
}

private fun TwoFactorSettingsState.atStep(step: TwoFactorStep) = TwoFactorSettingsState(status, hasPassword, step)

private fun TwoFactorSettingsState.withCodes(codes: List<String>) = atStep(TwoFactorStep.CODES).copy(
    status = status?.copy(enabled = true, recoveryCodesLeft = codes.size),
    recoveryCodes = codes,
)
