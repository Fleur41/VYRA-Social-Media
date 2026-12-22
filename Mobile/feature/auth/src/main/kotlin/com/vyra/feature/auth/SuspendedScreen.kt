package com.vyra.feature.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Decision
import com.vyra.core.data.ModerationRepository
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.ui.AppealForm
import com.vyra.core.ui.DecisionDetails
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.RetryRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SuspendedState(
    val decision: Decision? = null,
    val loadError: AppError? = null,
    /** The suspension ended meanwhile, or the page was open too long: signing in again tells which. */
    val over: Boolean = false,
    val message: String = "",
    val sending: Boolean = false,
    val error: AppError? = null,
)

@HiltViewModel
class SuspendedViewModel @Inject constructor(
    private val moderation: ModerationRepository,
    private val pending: PendingAuth,
) : ViewModel() {
    private val _state = MutableStateFlow(SuspendedState())
    val state: StateFlow<SuspendedState> = _state.asStateFlow()

    /** False when Android closed the app in between: the person has to sign in again. */
    val hasToken get() = pending.suspension != null

    init {
        load()
    }

    fun load() {
        val token = pending.suspension ?: return
        _state.update { it.copy(loadError = null) }
        viewModelScope.launch {
            when (val result = moderation.suspension(token)) {
                is Outcome.Success -> _state.update { it.copy(decision = result.data) }
                is Outcome.Failure -> _state.update { if (result.error.isGone) it.copy(over = true) else it.copy(loadError = result.error) }
            }
        }
    }

    fun onMessage(value: String) = _state.update { it.copy(message = value.take(ModerationRepository.MAX_APPEAL), error = null) }

    fun send() {
        val token = pending.suspension ?: return
        val form = _state.value
        if (form.message.isBlank() || form.sending) return
        _state.update { it.copy(sending = true, error = null) }
        viewModelScope.launch {
            when (val result = moderation.appealSuspension(token, form.message)) {
                is Outcome.Success -> _state.update {
                    it.copy(sending = false, decision = it.decision?.copy(appeal = result.data, canAppeal = false))
                }
                is Outcome.Failure -> _state.update {
                    if (result.error.isGone) it.copy(sending = false, over = true) else it.copy(sending = false, error = result.error)
                }
            }
        }
    }

    private val AppError.isGone get() = (this as? AppError.Api)?.status == 404
}

/** Instead of signing in: why the account is suspended, until when, and one appeal. */
@Composable
internal fun SuspendedScreen(onBack: () -> Unit, viewModel: SuspendedViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (!viewModel.hasToken) onBack() }
    if (state.over) {
        FormScreen(stringResource(R.string.suspended_over_title), onBack, subtitle = stringResource(R.string.suspended_over_body)) {
            VyraButton(stringResource(R.string.suspended_back), onBack, modifier = Modifier.fillMaxWidth())
        }
        return
    }
    FormScreen(stringResource(R.string.suspended_title), onBack, subtitle = stringResource(R.string.suspended_body)) {
        val decision = state.decision
        if (decision == null) {
            state.loadError?.let { RetryRow(it, viewModel::load) } ?: LoadingRow()
            return@FormScreen
        }
        DecisionDetails(
            decision,
            decision.appeal,
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp)).padding(16.dp),
        )
        if (decision.canAppeal) AppealForm(state.message, viewModel::onMessage, state.sending, state.error, viewModel::send)
    }
}
