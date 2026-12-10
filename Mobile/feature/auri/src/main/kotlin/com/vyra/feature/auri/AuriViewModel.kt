package com.vyra.feature.auri

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.AuriContext
import com.vyra.core.data.AuriDraft
import com.vyra.core.data.AuriDraftKind
import com.vyra.core.data.AuriDraftStatus
import com.vyra.core.data.AuriFeedback
import com.vyra.core.data.AuriMessage
import com.vyra.core.data.AuriReplyEvent
import com.vyra.core.data.AuriReplyStatus
import com.vyra.core.data.AuriRepository
import com.vyra.core.data.AuriSession
import com.vyra.core.data.AuriSettings
import com.vyra.core.data.AuriStatus
import com.vyra.core.data.MissionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

/** Something to say once, at the bottom of the screen. */
enum class AuriNotice { REPORTED, HISTORY_DELETED }

data class AuriState(
    /** `null` until it has loaded. */
    val status: AuriStatus? = null,
    val statusError: AppError? = null,
    /** `null` for a new conversation, which starts with the first message. */
    val sessionId: String? = null,
    /** Newest first. */
    val messages: List<AuriMessage> = emptyList(),
    val next: String? = null,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    /** AURI is writing: nothing else can be sent meanwhile. */
    val writing: Boolean = false,
    val input: String = "",
    val error: AppError? = null,
    val notice: AuriNotice? = null,
    /** Drafts being changed, confirmed or cancelled. */
    val busyDrafts: Set<String> = emptySet(),
) {
    val canSend get() = !writing && input.isNotBlank() && (status?.requestsLeft ?: 0) > 0
}

@HiltViewModel
class AuriViewModel @Inject constructor(
    private val auri: AuriRepository,
    private val missions: MissionRepository,
    account: AccountRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(AuriState())
    val state: StateFlow<AuriState> = _state.asStateFlow()

    /** For the greeting: the first name, or the username. */
    val name: StateFlow<String> = account.account
        .map { it?.displayName?.trim()?.substringBefore(' ')?.ifEmpty { null } ?: it?.username.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    val sessions: Flow<PagingData<AuriSession>> = auri.sessions().cachedIn(viewModelScope)

    private val _settings = MutableStateFlow<AuriSettings?>(null)
    val settings: StateFlow<AuriSettings?> = _settings.asStateFlow()

    private val _context = MutableStateFlow<AuriContext?>(null)
    val context: StateFlow<AuriContext?> = _context.asStateFlow()

    private var writing: Job? = null

    init {
        start()
    }

    /** Opens the conversation used most recently, if AURI can be used at all. */
    fun start() {
        _state.update { it.copy(statusError = null, loading = true) }
        viewModelScope.launch {
            val status = when (val result = auri.status()) {
                is Outcome.Success -> result.data
                is Outcome.Failure -> {
                    _state.update { it.copy(statusError = result.error, loading = false) }
                    return@launch
                }
            }
            _state.update { it.copy(status = status) }
            if (!status.isAvailable || !status.isEnabled) {
                _state.update { it.copy(loading = false) }
                return@launch
            }
            when (val latest = auri.latestSession()) {
                is Outcome.Success -> latest.data?.let { load(it.id) } ?: _state.update { it.copy(loading = false) }
                is Outcome.Failure -> _state.update { it.copy(loading = false, error = latest.error) }
            }
        }
    }

    fun onInput(text: String) = _state.update { it.copy(input = text.take(MAX_LENGTH)) }

    /** The suggestions on the first screen are sent as they are. */
    fun send(text: String = _state.value.input) {
        val question = text.trim()
        val current = _state.value
        if (current.writing || question.isEmpty() || (current.status?.requestsLeft ?: 0) <= 0) return
        val now = Instant.now()
        val local = AuriMessage(QUESTION, isOwn = true, question, AuriReplyStatus.COMPLETE, AuriFeedback.NONE, emptyList(), now)
        val reply = AuriMessage(REPLY, isOwn = false, "", AuriReplyStatus.STREAMING, AuriFeedback.NONE, emptyList(), now)
        _state.update { it.copy(writing = true, input = "", error = null, messages = listOf(reply, local) + it.messages) }
        writing = viewModelScope.launch {
            val sessionId = _state.value.sessionId ?: when (val created = auri.newSession()) {
                is Outcome.Success -> created.data.id.also { id -> _state.update { it.copy(sessionId = id) } }
                is Outcome.Failure -> return@launch notSent(question, created.error)
            }
            auri.send(sessionId, question).collect { event ->
                when (event) {
                    is AuriReplyEvent.Text -> editReply { it.copy(text = it.text + event.text) }
                    is AuriReplyEvent.Draft -> editReply { it.copy(drafts = it.drafts + event.draft) }
                    is AuriReplyEvent.Done -> {
                        _state.update { state ->
                            state.copy(
                                writing = false,
                                messages = state.messages.map { message ->
                                    when (message.id) {
                                        REPLY -> event.reply
                                        QUESTION -> message.copy(id = event.questionId)
                                        else -> message
                                    }
                                },
                            )
                        }
                        refreshStatus()
                    }
                    is AuriReplyEvent.Failed -> failed(question, event.error)
                }
            }
        }
    }

    /** AURI keeps what it wrote so far, marked as stopped. */
    fun stop() {
        val job = writing ?: return
        job.cancel()
        editReply { it.copy(status = AuriReplyStatus.STOPPED) }
        _state.update { it.copy(writing = false) }
        // The server saves the stopped reply with its id, which feedback and retrying need.
        val sessionId = _state.value.sessionId ?: return
        viewModelScope.launch {
            delay(SAVE_DELAY_MS)
            if (!_state.value.writing && _state.value.sessionId == sessionId) reload(sessionId)
        }
    }

    /** Only the latest reply can be written again. */
    fun retry(reply: AuriMessage) {
        if (_state.value.writing || reply.id == REPLY) return
        _state.update { state ->
            state.copy(
                writing = true,
                error = null,
                messages = state.messages.map { if (it.id == reply.id) it.copy(text = "", drafts = emptyList(), status = AuriReplyStatus.STREAMING) else it },
            )
        }
        writing = viewModelScope.launch {
            val result = auri.retry(reply.id)
            _state.update { state ->
                state.copy(
                    writing = false,
                    error = (result as? Outcome.Failure)?.error,
                    messages = state.messages.map { message ->
                        if (message.id != reply.id) message else (result as? Outcome.Success)?.data ?: reply
                    },
                )
            }
            refreshStatus()
        }
    }

    fun feedback(reply: AuriMessage, feedback: AuriFeedback, note: String = "") {
        replaceMessage(reply.id) { it.copy(feedback = feedback) }
        viewModelScope.launch {
            when (val result = auri.feedback(reply.id, feedback, note.trim())) {
                is Outcome.Success -> if (feedback == AuriFeedback.REPORT) _state.update { it.copy(notice = AuriNotice.REPORTED) }
                is Outcome.Failure -> {
                    replaceMessage(reply.id) { it.copy(feedback = reply.feedback) }
                    _state.update { it.copy(error = result.error) }
                }
            }
        }
    }

    fun editDraft(draft: AuriDraft, text: String) = changeDraft(draft) { auri.editDraft(draft, text.trim()) }

    /** Done with this person's own permissions, as if they had tapped the button themselves. */
    fun confirm(draft: AuriDraft) = changeDraft(draft) {
        auri.confirm(draft.id).also { result ->
            val done = (result as? Outcome.Success)?.data
            if (done?.kind == AuriDraftKind.JOIN_MISSION && done.status == AuriDraftStatus.CONFIRMED) missions.refreshMine()
        }
    }

    fun cancel(draft: AuriDraft) = changeDraft(draft) { auri.cancel(draft.id) }

    fun newConversation() {
        writing?.cancel()
        _state.update { it.copy(sessionId = null, messages = emptyList(), next = null, writing = false, error = null) }
    }

    fun open(session: AuriSession) {
        if (session.id == _state.value.sessionId) return
        writing?.cancel()
        _state.update { it.copy(writing = false, messages = emptyList(), next = null, loading = true) }
        viewModelScope.launch { load(session.id) }
    }

    fun delete(session: AuriSession) {
        viewModelScope.launch {
            when (val result = auri.deleteSession(session.id)) {
                is Outcome.Success -> if (session.id == _state.value.sessionId) newConversation()
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    fun deleteHistory() {
        viewModelScope.launch {
            when (val result = auri.deleteHistory()) {
                is Outcome.Success -> {
                    newConversation()
                    _state.update { it.copy(notice = AuriNotice.HISTORY_DELETED) }
                }
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    fun loadMore() {
        val current = _state.value
        val next = current.next ?: return
        val sessionId = current.sessionId ?: return
        if (current.loadingMore) return
        _state.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            val result = auri.messages(sessionId, next)
            _state.update { state ->
                if (state.sessionId != sessionId) return@update state.copy(loadingMore = false)
                when (result) {
                    is Outcome.Success -> state.copy(
                        loadingMore = false,
                        messages = state.messages + result.data.messages.filter { old -> state.messages.none { it.id == old.id } },
                        next = result.data.next,
                    )
                    is Outcome.Failure -> state.copy(loadingMore = false, error = result.error)
                }
            }
        }
    }

    fun loadSettings() {
        viewModelScope.launch {
            when (val result = auri.settings()) {
                is Outcome.Success -> _settings.value = result.data
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    fun updateSettings(enabled: Boolean? = null, saveHistory: Boolean? = null, personalization: Boolean? = null) {
        viewModelScope.launch {
            when (val result = auri.updateSettings(enabled, saveHistory, personalization)) {
                is Outcome.Success -> {
                    _settings.value = result.data
                    // Turning AURI on or off changes the whole screen.
                    if (enabled != null) start()
                }
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    fun loadContext() {
        viewModelScope.launch {
            when (val result = auri.context()) {
                is Outcome.Success -> _context.value = result.data
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    private suspend fun load(sessionId: String) {
        _state.update { it.copy(sessionId = sessionId, loading = true) }
        reload(sessionId)
    }

    private suspend fun reload(sessionId: String) {
        val result = auri.messages(sessionId)
        _state.update { state ->
            if (state.sessionId != sessionId) return@update state
            when (result) {
                is Outcome.Success -> state.copy(loading = false, messages = result.data.messages, next = result.data.next)
                is Outcome.Failure -> state.copy(loading = false, error = result.error)
            }
        }
    }

    private suspend fun refreshStatus() {
        (auri.status() as? Outcome.Success)?.data?.let { status -> _state.update { it.copy(status = status) } }
    }

    /** Nothing was saved: the question goes back into the box. */
    private fun notSent(question: String, error: AppError) {
        _state.update { state ->
            state.copy(
                writing = false,
                error = error,
                input = state.input.ifEmpty { question },
                messages = state.messages.filterNot { it.id == QUESTION || it.id == REPLY },
            )
        }
    }

    private suspend fun failed(question: String, error: AppError) {
        val reply = _state.value.messages.firstOrNull { it.id == REPLY }
        if (reply == null || reply.text.isEmpty() && reply.drafts.isEmpty()) {
            notSent(question, error)
        } else {
            // Part of it arrived: the server keeps that part, so show what it kept.
            editReply { it.copy(status = AuriReplyStatus.STOPPED) }
            _state.update { it.copy(writing = false, error = error) }
            _state.value.sessionId?.let { reload(it) }
        }
        // Turned off or out of requests meanwhile: the screen should say so.
        refreshStatus()
    }

    private fun editReply(change: (AuriMessage) -> AuriMessage) = replaceMessage(REPLY, change)

    private fun replaceMessage(id: String, change: (AuriMessage) -> AuriMessage) =
        _state.update { state -> state.copy(messages = state.messages.map { if (it.id == id) change(it) else it }) }

    private fun changeDraft(draft: AuriDraft, block: suspend () -> Outcome<AuriDraft>) {
        if (draft.id in _state.value.busyDrafts) return
        _state.update { it.copy(busyDrafts = it.busyDrafts + draft.id, error = null) }
        viewModelScope.launch {
            val result = block()
            _state.update { state ->
                val changed = (result as? Outcome.Success)?.data
                state.copy(
                    busyDrafts = state.busyDrafts - draft.id,
                    error = (result as? Outcome.Failure)?.error,
                    messages = if (changed == null) {
                        state.messages
                    } else {
                        state.messages.map { message ->
                            message.copy(drafts = message.drafts.map { if (it.id == draft.id) changed else it })
                        }
                    },
                )
            }
            // A draft that was already done, cancelled or expired elsewhere: show how it is now.
            if (result is Outcome.Failure) _state.value.sessionId?.let { reload(it) }
        }
    }

    companion object {
        /** The server's limit. */
        const val MAX_LENGTH = 4000
        internal const val QUESTION = "local-question"
        internal const val REPLY = "local-reply"
        private const val SAVE_DELAY_MS = 1_000L
    }
}
