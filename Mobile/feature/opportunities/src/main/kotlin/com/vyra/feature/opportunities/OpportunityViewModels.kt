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
import com.vyra.core.data.MAX_TOPICS
import com.vyra.core.data.NewOpportunity
import com.vyra.core.data.Opportunity
import com.vyra.core.data.OpportunityKind
import com.vyra.core.data.OpportunityRepository
import com.vyra.core.data.topicsOf
import com.vyra.core.data.topicsText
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
import java.time.temporal.ChronoUnit
import javax.inject.Inject

@Serializable
data object OpportunitiesRoute

@Serializable
data object NewOpportunityRoute

/** The same form, filled in. */
@Serializable
data class EditOpportunityRoute(val id: String)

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
    val topics: String = "",
    val kind: OpportunityKind? = null,
    val title: String = "",
    val description: String = "",
    val locationType: LocationType = LocationType.REMOTE,
    val locationText: String = "",
    val startDate: LocalDate? = null,
    val startTime: LocalTime? = null,
    val endDate: LocalDate? = null,
    val endTime: LocalTime? = null,
    val applyBy: LocalDate? = null,
    val isPaid: Boolean = false,
    val compensation: String = "",
    val link: String = "",
    val accessibilityNotes: String = "",
    /** Times are set in it, and the listing keeps it. */
    val zone: ZoneId,
    /** The listing being edited, as it was. */
    val original: Opportunity? = null,
    val loading: Boolean = false,
    val loadError: AppError? = null,
    val saving: Boolean = false,
    val error: AppError? = null,
    /** The listing's id, once it's published or changed. */
    val saved: String? = null,
) {
    val isChanged get() = original != null && original.toForm() != copy(saving = false, error = null, saved = null, loading = false)

    /** Dates that weren't touched stay as they were, to the second. */
    val startsAt get() = at(startDate, startTime, original?.startsAt)
    val endsAt get() = at(endDate, endTime, original?.endsAt)

    /** Open until the end of that day, unless the listing had its own time. */
    val applyByAt: Instant?
        get() = original?.applyBy?.takeIf { it.atZone(zone).toLocalDate() == applyBy } ?: at(applyBy, LocalTime.of(23, 59), null)

    private fun at(day: LocalDate?, time: LocalTime?, before: Instant?): Instant? {
        if (day == null || time == null) return null
        val picked = day.atTime(time).atZone(zone).toInstant()
        return before?.takeIf { it.truncatedTo(ChronoUnit.MINUTES) == picked } ?: picked
    }

    /** What the server would refuse anyway, checked before sending. */
    val missing: Missing?
        get() = when {
            kind == null -> Missing.KIND
            title.isBlank() -> Missing.TITLE
            description.isBlank() -> Missing.DESCRIPTION
            locationType != LocationType.REMOTE && locationText.isBlank() -> Missing.PLACE
            kind.needsStart && startDate == null -> Missing.START
            startDate != null && startTime == null -> Missing.START_TIME
            endDate != null && endTime == null -> Missing.END_TIME
            endsAt?.isBefore(startsAt ?: endsAt) == true -> Missing.END_BEFORE_START
            topicsOf(topics).size > MAX_TOPICS -> Missing.TOPICS
            link.isNotBlank() && !link.trim().startsWith("https://") -> Missing.HTTPS
            else -> null
        }

    val canSave get() = !saving && missing == null && (original == null || isChanged)

    enum class Missing { KIND, TITLE, DESCRIPTION, PLACE, START, START_TIME, END_TIME, END_BEFORE_START, TOPICS, HTTPS }
}

private fun Opportunity.toForm(): NewOpportunityState {
    val start = startsAt?.atZone(zone)?.toLocalDateTime()
    val end = endsAt?.atZone(zone)?.toLocalDateTime()
    return NewOpportunityState(
        topics = topics.joinToString(", "),
        kind = kind,
        title = title,
        description = description,
        locationType = locationType,
        locationText = locationText,
        startDate = start?.toLocalDate(),
        startTime = start?.toLocalTime()?.truncatedTo(ChronoUnit.MINUTES),
        endDate = end?.toLocalDate(),
        endTime = end?.toLocalTime()?.truncatedTo(ChronoUnit.MINUTES),
        applyBy = applyBy?.atZone(zone)?.toLocalDate(),
        isPaid = isPaid,
        compensation = compensation,
        link = link.orEmpty(),
        accessibilityNotes = accessibilityNotes,
        zone = zone,
        original = this,
    )
}

@HiltViewModel
class NewOpportunityViewModel(
    /** `null` for a new listing. */
    private val id: String?,
    private val opportunities: OpportunityRepository,
    private val clock: Clock,
) : ViewModel() {

    /** The new form's route has no id, the edit form's does. */
    @Inject constructor(handle: SavedStateHandle, opportunities: OpportunityRepository) :
        this(handle.get<String>("id"), opportunities, Clock.systemDefaultZone())

    /** A new listing's times are in the organizer's own zone; one being edited keeps its zone. */
    private val _state = MutableStateFlow(NewOpportunityState(zone = clock.zone, loading = id != null))
    val state: StateFlow<NewOpportunityState> = _state.asStateFlow()
    val isEditing get() = id != null

    init {
        load()
    }

    fun load() {
        if (id == null) return
        _state.update { it.copy(loading = true, loadError = null) }
        viewModelScope.launch {
            _state.value = when (val result = opportunities.opportunity(id)) {
                is Outcome.Success -> result.data.toForm()
                is Outcome.Failure -> _state.value.copy(loading = false, loadError = result.error)
            }
        }
    }

    fun onKind(value: OpportunityKind) = edit { it.copy(kind = value) }

    fun onTitle(value: String) = edit { it.copy(title = value.take(120)) }

    fun onDescription(value: String) = edit { it.copy(description = value.take(4000)) }

    fun onLocationType(value: LocationType) = edit { it.copy(locationType = value) }

    fun onLocationText(value: String) = edit { it.copy(locationText = value.take(120)) }

    /** Without a start there's no end either. */
    fun onStartDate(value: LocalDate?) = edit {
        if (value == null) it.copy(startDate = null, startTime = null, endDate = null, endTime = null) else it.copy(startDate = value)
    }

    fun onStartTime(value: LocalTime) = edit { it.copy(startTime = value) }

    fun onEndDate(value: LocalDate?) = edit { it.copy(endDate = value, endTime = if (value == null) null else it.endTime) }

    fun onEndTime(value: LocalTime) = edit { it.copy(endTime = value) }

    fun onTopics(value: String) = edit { it.copy(topics = topicsText(value)) }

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
                topics = topicsOf(form.topics),
                locationType = form.locationType,
                locationText = form.locationText,
                zone = form.zone,
                startsAt = form.startsAt,
                endsAt = form.endsAt,
                applyBy = form.applyByAt,
                isPaid = form.isPaid,
                compensation = form.compensation,
                link = form.link,
                accessibilityNotes = form.accessibilityNotes,
            )
            val result = if (id == null) opportunities.create(listing) else opportunities.update(id, listing)
            _state.update {
                when (result) {
                    is Outcome.Success -> it.copy(saving = false, saved = result.data.id)
                    is Outcome.Failure -> it.copy(saving = false, error = result.error)
                }
            }
        }
    }

    /** The first day that can still be picked. */
    fun today(): LocalDate = LocalDate.now(clock)

    private fun edit(change: (NewOpportunityState) -> NewOpportunityState) = _state.update { change(it).copy(error = null) }
}
