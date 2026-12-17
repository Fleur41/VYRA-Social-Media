package com.vyra.feature.safety

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.ReportReason
import com.vyra.core.data.ReportTarget
import com.vyra.core.data.SafetyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

/** [username] is who is responsible for what's reported. [id] is the same for a person. */
@Serializable
data class ReportRoute(val target: ReportTarget, val id: String, val username: String)

data class ReportState(
    val reason: ReportReason? = null,
    val details: String = "",
    val working: Boolean = false,
    val sent: Boolean = false,
    val blocked: Boolean = false,
    val error: AppError? = null,
)

@HiltViewModel
class ReportViewModel(
    val route: ReportRoute,
    private val safety: SafetyRepository,
    private val people: PeopleRepository,
) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, safety: SafetyRepository, people: PeopleRepository) :
        this(handle.toRoute<ReportRoute>(), safety, people)

    private val _state = MutableStateFlow(ReportState())
    val state: StateFlow<ReportState> = _state.asStateFlow()

    fun onReason(reason: ReportReason) = _state.update { it.copy(reason = reason, error = null) }

    /** Back from the details to the reasons; what was typed stays. */
    fun changeReason() = _state.update { if (it.working || it.sent) it else it.copy(reason = null, error = null) }

    fun onDetails(value: String) = _state.update { it.copy(details = value.take(MAX_DETAILS)) }

    fun send() {
        val reason = _state.value.reason ?: return
        run({ safety.report(route.target, route.id, reason, _state.value.details) }) { it.copy(sent = true) }
    }

    fun block() = run({ people.block(route.username) }) { it.copy(blocked = true) }

    private fun run(request: suspend () -> Outcome<Unit>, done: (ReportState) -> ReportState) {
        if (_state.value.working) return
        _state.update { it.copy(working = true, error = null) }
        viewModelScope.launch {
            val result = request()
            _state.update {
                val state = it.copy(working = false)
                if (result is Outcome.Failure) state.copy(error = result.error) else done(state)
            }
        }
    }

    private companion object {
        const val MAX_DETAILS = 1000
    }
}
