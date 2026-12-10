package com.vyra.feature.missions

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Enrollment
import com.vyra.core.data.EnrollmentChange
import com.vyra.core.data.Mission
import com.vyra.core.data.MissionRepository
import com.vyra.core.data.MissionSuggestions
import com.vyra.core.data.MissionSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data object MissionsRoute

@Serializable
data class MissionRoute(val slug: String)

@Serializable
data class EnrollmentRoute(val id: String)

data class MissionsState(
    val loading: Boolean = true,
    val error: AppError? = null,
    val suggestions: MissionSuggestions? = null,
    /** Missions that aren't suggested, so nothing shows twice. */
    val more: List<MissionSummary> = emptyList(),
    val points: Int? = null,
)

@HiltViewModel
class MissionsViewModel @Inject constructor(private val missions: MissionRepository) : ViewModel() {
    val mine: StateFlow<List<Enrollment>> = missions.mine

    private val _state = MutableStateFlow(MissionsState())
    val state: StateFlow<MissionsState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val mine = async { missions.refreshMine() }
            val suggested = async { missions.suggested() }
            val catalog = async { missions.catalog() }
            val points = async { missions.points() }
            val suggestions = (suggested.await() as? Outcome.Success)?.data
            val all = (catalog.await() as? Outcome.Success)?.data.orEmpty()
            val shown = suggestions?.missions.orEmpty().map { it.slug }.toSet()
            val failed = listOf(mine.await(), suggested.await(), catalog.await())
                .firstNotNullOfOrNull { (it as? Outcome.Failure)?.error }
            _state.value = MissionsState(
                loading = false,
                error = failed,
                suggestions = suggestions,
                more = all.filterNot { it.slug in shown },
                points = (points.await() as? Outcome.Success)?.data,
            )
        }
    }
}

/** For the card on AURI's first screen. */
@HiltViewModel
class MissionCardViewModel @Inject constructor(private val missions: MissionRepository) : ViewModel() {
    /** The mission to carry on with: the one started most recently that isn't finished. */
    val current: StateFlow<Enrollment?> = missions.mine.map { list -> list.firstOrNull { it.isOngoing } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch { missions.refreshMine() }
    }
}

data class MissionState(
    val mission: Mission? = null,
    val loadError: AppError? = null,
    val joining: Boolean = false,
    val joinError: AppError? = null,
    /** Opens the mission once it has started. */
    val started: String? = null,
)

@HiltViewModel
class MissionViewModel(private val slug: String, private val missions: MissionRepository) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, missions: MissionRepository) :
        this(handle.toRoute<MissionRoute>().slug, missions)

    private val _state = MutableStateFlow(MissionState())
    val state: StateFlow<MissionState> = _state.asStateFlow()

    /** Someone already on this mission carries on instead of starting again. */
    val ongoing: StateFlow<Enrollment?> = missions.mine
        .map { list -> list.firstOrNull { it.mission.slug == slug && it.isOngoing } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(loadError = null) }
        viewModelScope.launch {
            if (missions.mine.value.isEmpty()) missions.refreshMine()
            when (val result = missions.mission(slug)) {
                is Outcome.Success -> _state.update { it.copy(mission = result.data) }
                is Outcome.Failure -> _state.update { it.copy(loadError = result.error) }
            }
        }
    }

    fun join() {
        if (_state.value.joining) return
        _state.update { it.copy(joining = true, joinError = null) }
        viewModelScope.launch {
            when (val result = missions.join(slug)) {
                is Outcome.Success -> _state.update { it.copy(joining = false, started = result.data.id) }
                is Outcome.Failure -> _state.update { it.copy(joining = false, joinError = result.error) }
            }
        }
    }

    fun onOpened() = _state.update { it.copy(started = null) }
}

data class EnrollmentState(
    val loadError: AppError? = null,
    /** A step or a change being saved. */
    val busy: Boolean = false,
    val error: AppError? = null,
)

@HiltViewModel
class EnrollmentViewModel(private val id: String, private val missions: MissionRepository) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, missions: MissionRepository) :
        this(handle.toRoute<EnrollmentRoute>().id, missions)

    val enrollment: StateFlow<Enrollment?> = missions.mine.map { list -> list.firstOrNull { it.id == id } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), missions.mine.value.firstOrNull { it.id == id })

    private val _state = MutableStateFlow(EnrollmentState())
    val state: StateFlow<EnrollmentState> = _state.asStateFlow()

    init {
        load()
    }

    /** Again each time, since progress also comes from posting and following. */
    fun load() {
        _state.update { it.copy(loadError = null) }
        viewModelScope.launch {
            (missions.enrollment(id) as? Outcome.Failure)?.let { failed -> _state.update { it.copy(loadError = failed.error) } }
        }
    }

    fun completeStep(stepId: Int) = save { missions.completeStep(id, stepId) }

    fun change(change: EnrollmentChange) = save { missions.change(id, change) }

    fun setReminders(enabled: Boolean) = save { missions.setReminders(id, enabled) }

    fun dismissError() = _state.update { it.copy(error = null) }

    private fun save(block: suspend () -> Outcome<Enrollment>) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val failed = (block() as? Outcome.Failure)?.error
            _state.update { it.copy(busy = false, error = failed) }
        }
    }
}
