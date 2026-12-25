package com.vyra.feature.live

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.vyra.core.common.AppError
import com.vyra.core.common.AppScope
import com.vyra.core.common.Outcome
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.Community
import com.vyra.core.data.CommunityRepository
import com.vyra.core.data.Live
import com.vyra.core.data.LiveAudience
import com.vyra.core.data.LiveComment
import com.vyra.core.data.LivePass
import com.vyra.core.data.LiveRepository
import com.vyra.core.data.LiveStatus
import com.vyra.core.data.LiveUpdate
import com.vyra.core.data.User
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** With a community (its slug and name), only its lives. */
@Serializable
data class LivesRoute(val community: String? = null, val name: String? = null)

/** With a community, the live starts out set to its members. */
@Serializable
data class GoLiveRoute(val community: String? = null, val name: String? = null)

/** Where a community live goes. */
data class LiveCommunity(val slug: String, val name: String)

private fun SavedStateHandle.community(): LiveCommunity? = get<String>("community")?.let { LiveCommunity(it, get<String>("name").orEmpty()) }

@Serializable
data class LiveRoute(val id: String)

@Serializable
data class LiveViewersRoute(val id: String)

@HiltViewModel
class LivesViewModel @Inject constructor(handle: SavedStateHandle, lives: LiveRepository) : ViewModel() {
    val community = handle.community()
    private val version = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val onAir: Flow<PagingData<Live>> = version.flatMapLatest { lives.onAir(community?.slug) }.cachedIn(viewModelScope)

    @OptIn(ExperimentalCoroutinesApi::class)
    val comingUp: Flow<PagingData<Live>> = version.flatMapLatest { lives.comingUp(community?.slug) }.cachedIn(viewModelScope)

    /** Lives start and end all the time, so the lists are fetched again on coming back. */
    fun refresh() = version.update { it + 1 }
}

data class GoLiveState(
    val title: String = "",
    val audience: LiveAudience = LiveAudience.PUBLIC,
    /** Chosen when the audience is a community. */
    val community: LiveCommunity? = null,
    val chatEnabled: Boolean = true,
    /** Planned for [date] and [time] instead of starting right away. */
    val later: Boolean = false,
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    /** That moment has passed. */
    val tooEarly: Boolean = false,
    val creating: Boolean = false,
    val error: AppError? = null,
    /** Set up; the room screen puts it on air. */
    val createdId: String? = null,
) {
    val canCreate
        get() = !creating && title.isNotBlank() && !tooEarly &&
            (audience != LiveAudience.COMMUNITY || community != null) &&
            (!later || (date != null && time != null))

    internal companion object {
        const val MAX_TITLE = 100
    }
}

@HiltViewModel
class GoLiveViewModel(
    community: LiveCommunity?,
    private val lives: LiveRepository,
    communities: CommunityRepository,
    private val clock: Clock,
) : ViewModel() {
    @Inject constructor(handle: SavedStateHandle, lives: LiveRepository, communities: CommunityRepository) :
        this(handle.community(), lives, communities, Clock.systemDefaultZone())

    /** Those the person can go live in. */
    val communities: Flow<PagingData<Community>> = communities.mine().cachedIn(viewModelScope)

    private val _state = MutableStateFlow(
        GoLiveState(audience = if (community == null) LiveAudience.PUBLIC else LiveAudience.COMMUNITY, community = community),
    )
    val state: StateFlow<GoLiveState> = _state.asStateFlow()

    fun onTitle(value: String) = _state.update { it.copy(title = value.take(GoLiveState.MAX_TITLE), error = null) }
    fun onAudience(value: LiveAudience) = _state.update { it.copy(audience = value) }
    fun onCommunity(value: Community) = _state.update { it.copy(community = LiveCommunity(value.slug, value.name)) }
    fun onChat(value: Boolean) = _state.update { it.copy(chatEnabled = value) }
    fun onLater(value: Boolean) = _state.update { it.copy(later = value, tooEarly = false, error = null) }
    fun onWhen(date: LocalDate, time: LocalTime) =
        _state.update { it.copy(date = date, time = time, tooEarly = !startOf(date, time).isAfter(clock.instant()), error = null) }

    fun today(): LocalDate = LocalDate.now(clock)
    private fun startOf(date: LocalDate, time: LocalTime): Instant = date.atTime(time).atZone(clock.zone).toInstant()

    fun create() {
        val form = _state.value
        if (!form.canCreate) return
        val startsAt = if (form.later && form.date != null && form.time != null) startOf(form.date, form.time) else null
        // The form may have been open for a while.
        if (startsAt != null && !startsAt.isAfter(clock.instant())) return _state.update { it.copy(tooEarly = true) }
        _state.update { it.copy(creating = true, error = null) }
        viewModelScope.launch {
            val community = form.community?.slug.takeIf { form.audience == LiveAudience.COMMUNITY }
            val result = lives.create(form.title, form.audience, form.chatEnabled, community, startsAt)
            _state.update {
                when (result) {
                    is Outcome.Success -> it.copy(creating = false, createdId = result.data.id)
                    is Outcome.Failure -> it.copy(creating = false, error = result.error)
                }
            }
        }
    }

    fun opened() = _state.update { it.copy(createdId = null) }
}

enum class RoomPhase {
    LOADING,

    /** The host's own live, waiting for camera and microphone permission. */
    READY,
    CONNECTING,
    ON_AIR,

    /** Not started yet: nothing to watch. */
    NOT_STARTED,

    /** The host called off a planned live. */
    CANCELLED,
    ENDED,

    /** The host removed this person. */
    REMOVED,

    /** The video stopped and didn't come back; it can be tried again. */
    LOST,
    FAILED,
}

data class LiveRoomState(
    val phase: RoomPhase = RoomPhase.LOADING,
    val live: Live? = null,
    val isHost: Boolean = false,
    val myId: String? = null,
    val comments: List<LiveComment> = emptyList(),
    val draft: String = "",
    val sending: Boolean = false,
    val microphoneOn: Boolean = true,
    val noticeShown: Boolean = true,
    /** A planned live is being moved or cancelled, or its reminder set. */
    val changing: Boolean = false,
    val error: AppError? = null,
)

@HiltViewModel
class LiveRoomViewModel(
    private val id: String,
    private val lives: LiveRepository,
    private val accounts: AccountRepository,
    mediaFactory: LiveMediaFactory,
    /** Leaving must reach the server even as the screen closes. */
    private val appScope: CoroutineScope,
) : ViewModel() {

    @Inject constructor(
        handle: SavedStateHandle,
        lives: LiveRepository,
        accounts: AccountRepository,
        mediaFactory: LiveMediaFactory,
        @AppScope appScope: CoroutineScope,
    ) : this(handle.toRoute<LiveRoute>().id, lives, accounts, mediaFactory, appScope)

    val media: LiveMedia = mediaFactory.create()

    private val _state = MutableStateFlow(LiveRoomState())
    val state: StateFlow<LiveRoomState> = _state.asStateFlow()

    private var watching = false
    private var polling: Job? = null

    init {
        load()
        viewModelScope.launch { lives.updates(id).collect(::apply) }
        viewModelScope.launch {
            media.state.collect { media ->
                if (media == MediaState.LOST && _state.value.phase == RoomPhase.ON_AIR) checkWhyLost()
            }
        }
    }

    fun load() {
        _state.update { it.copy(phase = RoomPhase.LOADING, error = null) }
        viewModelScope.launch {
            val live = when (val result = lives.live(id)) {
                is Outcome.Success -> result.data
                is Outcome.Failure -> return@launch _state.update { it.copy(phase = RoomPhase.FAILED, error = result.error) }
            }
            val me = accounts.account.first()?.id
            val isHost = live.host.id == me
            _state.update { it.copy(live = live, isHost = isHost, myId = me) }
            when {
                live.status == LiveStatus.ENDED -> _state.update { it.copy(phase = RoomPhase.ENDED) }
                // The host decides when; the screen asks for the camera first.
                isHost -> _state.update { it.copy(phase = RoomPhase.READY) }
                live.status == LiveStatus.SCHEDULED -> waitForStart()
                else -> connect()
            }
        }
    }

    /** Nobody but the host is told when a live they have open starts, so it's asked for now and then. */
    private fun waitForStart() {
        _state.update { it.copy(phase = RoomPhase.NOT_STARTED) }
        polling?.cancel()
        polling = viewModelScope.launch {
            while (true) {
                delay(VIEWER_POLL_MS)
                val live = when (val result = lives.live(id)) {
                    is Outcome.Success -> result.data
                    is Outcome.Failure -> {
                        // Cancelled, unless it's only the connection.
                        if ((result.error as? AppError.Api)?.status != 404) continue
                        return@launch _state.update { it.copy(phase = RoomPhase.CANCELLED) }
                    }
                }
                _state.update { it.copy(live = live) }
                when (live.status) {
                    LiveStatus.SCHEDULED -> Unit
                    LiveStatus.LIVE -> return@launch connect()
                    LiveStatus.ENDED -> return@launch _state.update { it.copy(phase = RoomPhase.ENDED) }
                }
            }
        }
    }

    /** The host, once the camera and microphone are allowed; or a viewer trying again. */
    fun connect() {
        val host = _state.value.isHost
        _state.update { it.copy(phase = RoomPhase.CONNECTING, error = null) }
        viewModelScope.launch {
            val pass = when (val result = if (host) lives.start(id) else lives.join(id)) {
                is Outcome.Success -> result.data
                is Outcome.Failure -> return@launch failed(result.error)
            }
            watching = !host
            _state.update { it.copy(live = pass.live, noticeShown = false) }
            if (!joinMedia(pass, publish = host)) return@launch
            _state.update { it.copy(phase = RoomPhase.ON_AIR, microphoneOn = true) }
            loadComments()
            pollViewers()
        }
    }

    private suspend fun joinMedia(pass: LivePass, publish: Boolean): Boolean = try {
        media.connect(pass.url, pass.token, publish)
        true
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        failed(AppError.Offline)
        false
    }

    /** A refusal often means it ended meanwhile, so that's checked before saying it failed. */
    private suspend fun failed(error: AppError) {
        val live = (lives.live(id) as? Outcome.Success)?.data
        _state.update {
            when (live?.status) {
                LiveStatus.ENDED -> it.copy(live = live, phase = RoomPhase.ENDED)
                else -> it.copy(phase = RoomPhase.FAILED, error = error)
            }
        }
    }

    private suspend fun checkWhyLost() {
        val live = (lives.live(id) as? Outcome.Success)?.data
        _state.update {
            if (it.phase != RoomPhase.ON_AIR) return@update it
            when (live?.status) {
                LiveStatus.ENDED -> it.copy(live = live, phase = RoomPhase.ENDED)
                else -> it.copy(phase = RoomPhase.LOST)
            }
        }
        if (_state.value.phase == RoomPhase.ENDED) media.release()
    }

    private fun loadComments() {
        viewModelScope.launch {
            (lives.comments(id) as? Outcome.Success)?.data?.let { loaded ->
                _state.update { state -> state.copy(comments = merge(loaded, state.comments)) }
            }
        }
    }

    /** The count isn't sent as people come and go, so it's asked for now and then. */
    private fun pollViewers() {
        polling?.cancel()
        polling = viewModelScope.launch {
            while (isActive) {
                delay(VIEWER_POLL_MS)
                (lives.live(id) as? Outcome.Success)?.data?.let { apply(LiveUpdate.Changed(it)) }
            }
        }
    }

    private fun apply(update: LiveUpdate) {
        when (update) {
            is LiveUpdate.Changed -> {
                _state.update { it.copy(live = update.live) }
                if (update.live.status == LiveStatus.ENDED) stop(RoomPhase.ENDED)
            }
            is LiveUpdate.Commented -> _state.update { it.copy(comments = merge(it.comments, listOf(update.comment))) }
            is LiveUpdate.CommentRemoved -> _state.update { state ->
                state.copy(comments = state.comments.filterNot { it.id == update.commentId })
            }
            LiveUpdate.Removed -> {
                watching = false
                stop(RoomPhase.REMOVED)
            }
        }
    }

    private fun stop(phase: RoomPhase) {
        polling?.cancel()
        _state.update { it.copy(phase = phase) }
        media.release()
    }

    fun onDraft(value: String) = _state.update { it.copy(draft = value.take(LiveRepository.MAX_COMMENT)) }

    fun send() {
        val draft = _state.value.draft.trim()
        if (draft.isEmpty() || _state.value.sending) return
        _state.update { it.copy(sending = true) }
        viewModelScope.launch {
            when (val result = lives.comment(id, draft)) {
                is Outcome.Success -> _state.update {
                    it.copy(sending = false, draft = "", comments = merge(it.comments, listOf(result.data)))
                }
                is Outcome.Failure -> _state.update { it.copy(sending = false, error = result.error) }
            }
        }
    }

    fun deleteComment(comment: LiveComment) {
        viewModelScope.launch {
            when (val result = lives.deleteComment(comment.id)) {
                is Outcome.Success -> apply(LiveUpdate.CommentRemoved(comment.id))
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    fun toggleMicrophone() {
        val on = !_state.value.microphoneOn
        _state.update { it.copy(microphoneOn = on) }
        viewModelScope.launch { media.setMicrophone(on) }
    }

    fun switchCamera() = media.switchCamera()

    fun setChat(enabled: Boolean) {
        viewModelScope.launch {
            when (val result = lives.setChat(id, enabled)) {
                is Outcome.Success -> apply(LiveUpdate.Changed(result.data))
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    fun end() {
        viewModelScope.launch {
            when (val result = lives.end(id)) {
                is Outcome.Success -> apply(LiveUpdate.Changed(result.data))
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    fun reschedule(startsAt: Instant) = change {
        when (val result = lives.reschedule(id, startsAt)) {
            is Outcome.Success -> _state.update { it.copy(live = result.data) }
            is Outcome.Failure -> _state.update { it.copy(error = result.error) }
        }
    }

    fun setReminder(on: Boolean) = change {
        when (val result = lives.setReminder(id, on)) {
            is Outcome.Success -> _state.update { it.copy(live = result.data) }
            is Outcome.Failure -> _state.update { it.copy(error = result.error) }
        }
    }

    fun cancelPlan(onDone: () -> Unit) = change {
        when (val result = lives.cancel(id)) {
            is Outcome.Success -> onDone()
            is Outcome.Failure -> _state.update { it.copy(error = result.error) }
        }
    }

    private fun change(work: suspend () -> Unit) {
        if (_state.value.changing) return
        _state.update { it.copy(changing = true, error = null) }
        viewModelScope.launch {
            work()
            _state.update { it.copy(changing = false) }
        }
    }

    /** The host leaves before going on air: the live isn't kept waiting, unless it's planned for a set time. */
    fun cancelSetup(onDone: () -> Unit) {
        val live = _state.value.live
        if (!_state.value.isHost || live?.status != LiveStatus.SCHEDULED || live.isPlanned) return onDone()
        appScope.launch { lives.cancel(id) }
        onDone()
    }

    fun dismissNotice() = _state.update { it.copy(noticeShown = true) }
    fun dismissError() = _state.update { it.copy(error = null) }

    override fun onCleared() {
        media.release()
        if (watching) appScope.launch { lives.leave(id) }
    }

    internal companion object {
        const val VIEWER_POLL_MS = 15_000L

        /** In order, each comment once, keeping only the newest. */
        fun merge(first: List<LiveComment>, second: List<LiveComment>): List<LiveComment> =
            (first + second).distinctBy { it.id }.sortedBy { it.createdAt }.takeLast(LiveRepository.LATEST_COMMENTS)
    }
}

data class ViewersState(val removing: String? = null, val error: AppError? = null)

@HiltViewModel
class LiveViewersViewModel(private val id: String, private val lives: LiveRepository) : ViewModel() {
    @Inject constructor(handle: SavedStateHandle, lives: LiveRepository) : this(handle.toRoute<LiveViewersRoute>().id, lives)

    private val version = MutableStateFlow(0)
    private val _state = MutableStateFlow(ViewersState())
    val state: StateFlow<ViewersState> = _state.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val viewers: Flow<PagingData<User>> = version.flatMapLatest { lives.viewers(id) }.cachedIn(viewModelScope)

    /** They're taken out at once and can't come back to this live. */
    fun remove(user: User, onDone: () -> Unit) {
        _state.update { it.copy(removing = user.username, error = null) }
        viewModelScope.launch {
            when (val result = lives.removeViewer(id, user.username)) {
                is Outcome.Success -> {
                    _state.update { it.copy(removing = null) }
                    version.update { it + 1 }
                    onDone()
                }
                is Outcome.Failure -> _state.update { it.copy(removing = null, error = result.error) }
            }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }
}
