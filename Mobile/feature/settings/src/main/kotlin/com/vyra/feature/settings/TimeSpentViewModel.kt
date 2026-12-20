package com.vyra.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.ScreenTime
import com.vyra.core.data.ScreenTimeRepository
import com.vyra.core.data.TimeLimits
import com.vyra.core.data.TimeReminder
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data object TimeSpentRoute

data class TimeSpentState(val time: ScreenTime? = null, val saving: Boolean = false, val error: AppError? = null)

/** A limit is saved as it's chosen, and goes back if the server doesn't take it. */
@HiltViewModel
class TimeSpentViewModel @Inject constructor(private val screenTime: ScreenTimeRepository) : ViewModel() {
    private val _state = MutableStateFlow(TimeSpentState())
    val state: StateFlow<TimeSpentState> = _state.asStateFlow()

    /** Each time the page is shown: time goes on, and limits may have been changed on another device. */
    fun load() {
        _state.update { it.copy(error = null) }
        val limits = _state.value.time?.limits
        viewModelScope.launch {
            val result = screenTime.load()
            _state.update {
                when {
                    // A limit chosen meanwhile is newer.
                    it.saving || it.time?.limits != limits -> it
                    result is Outcome.Success -> it.copy(time = result.data)
                    else -> it.copy(error = (result as Outcome.Failure).error)
                }
            }
        }
    }

    fun setDailyLimit(minutes: Int?) = change { it.copy(daily = minutes) }

    fun setBreaks(minutes: Int?) = change { it.copy(breaks = minutes) }

    fun dismissError() = _state.update { it.copy(error = null) }

    private fun change(apply: (TimeLimits) -> TimeLimits) {
        val before = _state.value
        val time = before.time ?: return
        val limits = apply(time.limits)
        if (before.saving || limits == time.limits) return
        _state.value = TimeSpentState(time.copy(limits = limits), saving = true)
        viewModelScope.launch {
            val failure = screenTime.setLimits(limits) as? Outcome.Failure
            _state.update { if (failure == null) it.copy(saving = false) else before.copy(error = failure.error) }
        }
    }
}

@HiltViewModel
class TimeRemindersViewModel @Inject constructor(private val screenTime: ScreenTimeRepository) : ViewModel() {
    val reminder: StateFlow<TimeReminder?> = screenTime.reminder

    suspend fun count() = screenTime.count()

    fun dismiss() {
        viewModelScope.launch { screenTime.dismiss() }
    }
}
