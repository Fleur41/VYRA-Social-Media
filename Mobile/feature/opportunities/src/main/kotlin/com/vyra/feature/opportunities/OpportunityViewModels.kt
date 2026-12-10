package com.vyra.feature.opportunities

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.InterestedPerson
import com.vyra.core.data.LocationType
import com.vyra.core.data.NewOpportunity
import com.vyra.core.data.Opportunity
import com.vyra.core.data.OpportunityKind
import com.vyra.core.data.OpportunityRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

@Serializable
data object OpportunitiesRoute

@Serializable
data object NewOpportunityRoute

@Serializable
data class OpportunityRoute(val id: String)

@Serializable
data class InterestedRoute(val id: String)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class OpportunitiesViewModel @Inject constructor(private val opportunities: OpportunityRepository) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()
    private val _kind = MutableStateFlow<OpportunityKind?>(null)
    val kind: StateFlow<OpportunityKind?> = _kind.asStateFlow()
    private val version = MutableStateFlow(0)

    /** Searches once typing pauses; a kind applies at once. */
    val discover: Flow<PagingData<Opportunity>> =
        combine(_query.map(String::trim).debounce(300).distinctUntilChanged(), _kind, version) { query, kind, _ -> query to kind }
            .flatMapLatest { (query, kind) -> opportunities.discover(query, kind) }
            .cachedIn(viewModelScope)

    val saved: Flow<PagingData<Opportunity>> = version.flatMapLatest { opportunities.saved() }.cachedIn(viewModelScope)
    val mine: Flow<PagingData<Opportunity>> = version.flatMapLatest { opportunities.mine() }.cachedIn(viewModelScope)

    fun onQuery(value: String) {
        _query.value = value.take(100)
    }

    /** The same kind again shows every kind. */
    fun onKind(value: OpportunityKind) = _kind.update { if (it == value) null else value }

    /** Coming back from a listing that was saved, answered or changed. */
    fun refresh() = version.update { it + 1 }
}

data class OpportunityState(
    val opportunity: Opportunity? = null,
    val loadError: AppError? = null,
    /** Saving, answering or changing the listing. */
    val busy: Boolean = false,
    val error: AppError? = null,
    /** Deleted: the screen closes. */
    val gone: Boolean = false,
)

@HiltViewModel
class OpportunityViewModel(
    private val id: String,
    private val opportunities: OpportunityRepository,
    accounts: AccountRepository,
) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, opportunities: OpportunityRepository, accounts: AccountRepository) :
        this(handle.toRoute<OpportunityRoute>().id, opportunities, accounts)

    private val _state = MutableStateFlow(OpportunityState())
    val state: StateFlow<OpportunityState> = _state.asStateFlow()

    val me: StateFlow<String?> = accounts.account.map { it?.username }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(loadError = null) }
        viewModelScope.launch {
            when (val result = opportunities.opportunity(id)) {
                is Outcome.Success -> _state.update { it.copy(opportunity = result.data) }
                is Outcome.Failure -> _state.update { it.copy(loadError = result.error) }
            }
        }
    }

    fun save(remind: Boolean) = change { opportunities.save(id, remind) }

    fun unsave() = change { opportunities.unsave(id) }

    fun respond(message: String) = change { opportunities.respond(id, message.take(MAX_NOTE)) }

    fun withdraw() = change { opportunities.withdraw(id) }

    fun setOpen(open: Boolean) = change { opportunities.setOpen(id, open) }

    fun delete() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            when (val result = opportunities.delete(id)) {
                is Outcome.Success -> _state.update { it.copy(busy = false, gone = true) }
                is Outcome.Failure -> _state.update { it.copy(busy = false, error = result.error) }
            }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    private fun change(block: suspend () -> Outcome<Opportunity>) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            when (val result = block()) {
                is Outcome.Success -> _state.update { it.copy(busy = false, opportunity = result.data) }
                is Outcome.Failure -> _state.update { it.copy(busy = false, error = result.error) }
            }
        }
    }

    internal companion object {
        const val MAX_NOTE = 1000
    }
}

@HiltViewModel
class InterestedViewModel(id: String, opportunities: OpportunityRepository) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, opportunities: OpportunityRepository) :
        this(handle.toRoute<InterestedRoute>().id, opportunities)

    val people: Flow<PagingData<InterestedPerson>> = opportunities.interested(id).cachedIn(viewModelScope)
}

data class NewOpportunityState(
    val kind: OpportunityKind? = null,
    val title: String = "",
    val description: String = "",
    val locationType: LocationType = LocationType.REMOTE,
    val locationText: String = "",
    val startDate: LocalDate? = null,
    val startTime: LocalTime? = null,
    val applyBy: LocalDate? = null,
    val isPaid: Boolean = false,
    val compensation: String = "",
    val link: String = "",
    val accessibilityNotes: String = "",
    val saving: Boolean = false,
    val error: AppError? = null,
    val created: String? = null,
) {
    /** What the server would refuse anyway, checked before sending. */
    val missing: Missing?
        get() = when {
            kind == null -> Missing.KIND
            title.isBlank() -> Missing.TITLE
            description.isBlank() -> Missing.DESCRIPTION
            locationType != LocationType.REMOTE && locationText.isBlank() -> Missing.PLACE
            kind.needsStart && startDate == null -> Missing.START
            startDate != null && startTime == null -> Missing.START_TIME
            link.isNotBlank() && !link.trim().startsWith("https://") -> Missing.HTTPS
            else -> null
        }

    val canSave get() = !saving && missing == null

    enum class Missing { KIND, TITLE, DESCRIPTION, PLACE, START, START_TIME, HTTPS }
}

@HiltViewModel
class NewOpportunityViewModel(
    private val opportunities: OpportunityRepository,
    private val clock: Clock,
) : ViewModel() {

    @Inject constructor(opportunities: OpportunityRepository) : this(opportunities, Clock.systemDefaultZone())

    /** Times are set in the organizer's own zone, and the listing keeps it. */
    val zone: ZoneId get() = clock.zone

    private val _state = MutableStateFlow(NewOpportunityState())
    val state: StateFlow<NewOpportunityState> = _state.asStateFlow()

    fun onKind(value: OpportunityKind) = edit { it.copy(kind = value) }

    fun onTitle(value: String) = edit { it.copy(title = value.take(120)) }

    fun onDescription(value: String) = edit { it.copy(description = value.take(4000)) }

    fun onLocationType(value: LocationType) = edit { it.copy(locationType = value) }

    fun onLocationText(value: String) = edit { it.copy(locationText = value.take(120)) }

    fun onStartDate(value: LocalDate?) = edit { it.copy(startDate = value, startTime = if (value == null) null else it.startTime) }

    fun onStartTime(value: LocalTime) = edit { it.copy(startTime = value) }

    fun onApplyBy(value: LocalDate?) = edit { it.copy(applyBy = value) }

    fun onPaid(value: Boolean) = edit { it.copy(isPaid = value) }

    fun onCompensation(value: String) = edit { it.copy(compensation = value.take(120)) }

    fun onLink(value: String) = edit { it.copy(link = value.trim().take(500)) }

    fun onAccessibility(value: String) = edit { it.copy(accessibilityNotes = value.take(500)) }

    fun save() {
        val form = _state.value
        val kind = form.kind
        if (!form.canSave || kind == null) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val listing = NewOpportunity(
                kind = kind,
                title = form.title,
                description = form.description,
                locationType = form.locationType,
                locationText = form.locationText,
                zone = zone,
                startsAt = form.startTime?.let { time -> form.startDate?.atTime(time)?.atZone(zone)?.toInstant() },
                // Open until the end of that day.
                applyBy = form.applyBy?.atTime(LocalTime.of(23, 59))?.atZone(zone)?.toInstant(),
                isPaid = form.isPaid,
                compensation = form.compensation,
                link = form.link,
                accessibilityNotes = form.accessibilityNotes,
            )
            _state.update {
                when (val result = opportunities.create(listing)) {
                    is Outcome.Success -> it.copy(saving = false, created = result.data.id)
                    is Outcome.Failure -> it.copy(saving = false, error = result.error)
                }
            }
        }
    }

    /** The first day that can still be picked. */
    fun today(): Instant = clock.instant()

    private fun edit(change: (NewOpportunityState) -> NewOpportunityState) = _state.update { change(it).copy(error = null) }
}
