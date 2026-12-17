package com.vyra.feature.chat

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.AttachmentKind
import com.vyra.core.data.Chat
import com.vyra.core.data.ChatBox
import com.vyra.core.data.ChatFile
import com.vyra.core.data.ChatList
import com.vyra.core.data.ChatMessage
import com.vyra.core.data.ChatRepository
import com.vyra.core.data.ChatStatus
import com.vyra.core.data.ChatThread
import com.vyra.core.data.DocumentReader
import com.vyra.core.data.FileProblem
import com.vyra.core.data.PeopleList
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.User
import com.vyra.core.data.VideoReader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.File
import java.util.UUID
import javax.inject.Inject

/** A chat by its [id], or the one with [username], which may not exist yet. */
@Serializable
data class ChatRoute(val id: String = "", val username: String = "")

@Serializable
data class SendPostRoute(val postId: String)

@Serializable
/** A chat's details: the person or the group, and what you can do with the chat. */
data class ChatDetailsRoute(val id: String)

@Serializable
data class AddPeopleRoute(val id: String)

data class ChatListState(val refreshing: Boolean = false, val error: AppError? = null)

@HiltViewModel
class ChatsViewModel @Inject constructor(private val chats: ChatRepository) : ViewModel() {
    val inbox = chats.chats(ChatBox.INBOX).state()
    val requests = chats.chats(ChatBox.REQUESTS).state()

    private val _state = MutableStateFlow(ChatListState())
    val state: StateFlow<ChatListState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        _state.update { it.copy(refreshing = true) }
        viewModelScope.launch {
            val results = listOf(chats.refresh(ChatBox.INBOX), chats.refresh(ChatBox.REQUESTS))
            _state.value = ChatListState(error = results.firstNotNullOfOrNull { (it as? Outcome.Failure)?.error })
        }
    }

    fun loadMore(box: ChatBox) {
        viewModelScope.launch { chats.loadMore(box) }
    }

    private fun Flow<ChatList>.state() = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatList())
}

data class ChatDraft(val text: String = "", val quoted: ChatMessage? = null, val file: ChatFile? = null) {
    val canSend get() = text.isNotBlank() || file != null
}

data class ChatScreenState(
    /** Nothing could be loaded. */
    val loadError: AppError? = null,
    /** Something else didn't work; the chat stays. */
    val actionError: AppError? = null,
    /** Accepting, leaving or blocking. */
    val changing: Boolean = false,
    val closed: Boolean = false,
    /** Why the chosen file can't be sent. */
    val fileProblem: FileProblem? = null,
)

@HiltViewModel
class ChatViewModel(
    private val route: ChatRoute,
    private val chats: ChatRepository,
    private val people: PeopleRepository,
    private val videos: VideoReader,
    private val documents: DocumentReader,
) : ViewModel() {

    @Inject constructor(
        handle: SavedStateHandle,
        chats: ChatRepository,
        people: PeopleRepository,
        videos: VideoReader,
        documents: DocumentReader,
    ) : this(handle.toRoute<ChatRoute>(), chats, people, videos, documents)

    private val id = MutableStateFlow(route.id.ifEmpty { null })

    @OptIn(ExperimentalCoroutinesApi::class)
    val thread: StateFlow<ChatThread> = id.flatMapLatest { if (it == null) flowOf(ChatThread()) else chats.thread(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatThread())

    private val _state = MutableStateFlow(ChatScreenState())
    val state: StateFlow<ChatScreenState> = _state.asStateFlow()

    private val _draft = MutableStateFlow(ChatDraft())
    val draft: StateFlow<ChatDraft> = _draft.asStateFlow()

    private var lastTyping = 0L

    init {
        // Once now, and again after every reconnection.
        viewModelScope.launch { chats.connections.collectLatest { load() } }
    }

    fun retry() {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        _state.update { it.copy(loadError = null) }
        val result = when (val chat = id.value?.let { Outcome.Success(it) } ?: chats.start(route.username)) {
            is Outcome.Success -> {
                id.value = chat.data
                chats.open(chat.data)
            }
            is Outcome.Failure -> chat
        }
        if (result is Outcome.Failure) _state.update { it.copy(loadError = result.error) }
    }

    fun loadOlder() {
        val chat = id.value ?: return
        viewModelScope.launch { chats.loadOlder(chat).report() }
    }

    /** Called when the newest message is really on screen. */
    fun markRead() {
        val chat = id.value ?: return
        // Not told to the person: it's tried again with the next message.
        viewModelScope.launch { chats.markRead(chat) }
    }

    fun onText(value: String) {
        _draft.update { it.copy(text = value.take(ChatRepository.MAX_TEXT)) }
        val chat = id.value ?: return
        val now = System.nanoTime() / 1_000_000
        if (value.isBlank()) {
            stopTyping()
        } else if (lastTyping == 0L || now - lastTyping > TYPING_EVERY) {
            lastTyping = now
            chats.setTyping(chat, true)
        }
    }

    private fun stopTyping() {
        if (lastTyping != 0L) id.value?.let { chats.setTyping(it, false) }
        lastTyping = 0
    }

    fun onPicked(uri: String) = _draft.update {
        it.copy(file = ChatFile(uri, if (videos.isVideo(uri)) AttachmentKind.VIDEO else AttachmentKind.PHOTO))
    }

    /** A document: checked at once, so the person needn't wait for the upload to hear it's too big. */
    fun onPickedFile(uri: String) {
        viewModelScope.launch {
            val document = documents.read(uri)
            val problem = document?.problem(isVoice = false) ?: FileProblem.UNREADABLE.takeIf { document == null }
            if (problem != null) {
                _state.update { it.copy(fileProblem = problem) }
            } else if (document != null) {
                _draft.update { it.copy(file = ChatFile(uri, AttachmentKind.FILE, name = document.name)) }
            }
        }
    }

    fun fileProblemShown() = _state.update { it.copy(fileProblem = null) }

    /** Where to record a voice note. */
    fun newRecording(): File = documents.newRecording()

    /** Sent on its own, answering the message being replied to, if any. */
    fun sendVoice(file: File, seconds: Double) {
        val chat = id.value ?: run {
            file.delete()
            return
        }
        val quoted = _draft.value.quoted
        chats.send(chat, "", quoted, ChatFile(file.toURI().toString(), AttachmentKind.VOICE, seconds = seconds))
        _draft.update { it.copy(quoted = null) }
    }

    fun removeFile() = _draft.update { it.copy(file = null) }

    fun quote(message: ChatMessage?) = _draft.update { it.copy(quoted = message) }

    fun send() {
        val chat = id.value ?: return
        val draft = _draft.value
        if (!draft.canSend) return
        chats.send(chat, draft.text, draft.quoted, draft.file)
        _draft.value = ChatDraft()
        stopTyping()
    }

    fun sendAgain(message: ChatMessage) = chats.retry(message)

    fun discard(message: ChatMessage) = chats.discard(message)

    /** Choosing the same reaction again takes it back. */
    fun react(message: ChatMessage, emoji: String) {
        viewModelScope.launch { chats.react(message, emoji.takeIf { it != message.myReaction }).report() }
    }

    fun unsend(message: ChatMessage) {
        viewModelScope.launch { chats.unsend(message).report() }
    }

    fun hide(message: ChatMessage) {
        viewModelScope.launch { chats.hide(message).report() }
    }

    fun setMuted(muted: Boolean) {
        val chat = id.value ?: return
        viewModelScope.launch { chats.setMuted(chat, muted).report() }
    }

    fun accept() = change(closes = false) { chats.answerRequest(it, accept = true) }

    fun decline() = change(closes = true) { chats.answerRequest(it, accept = false) }

    fun leave() = change(closes = true) { chats.leave(it) }

    fun block(user: User) = change(closes = true) { chat ->
        val isRequest = thread.value.chat?.status == ChatStatus.REQUEST
        val blocked = people.block(user.username)
        if (blocked is Outcome.Success && isRequest) chats.answerRequest(chat, accept = false) else blocked
    }

    fun errorShown() = _state.update { it.copy(actionError = null) }

    private fun change(closes: Boolean, action: suspend (String) -> Outcome<Unit>) {
        val chat = id.value ?: return
        if (_state.value.changing) return
        _state.update { it.copy(changing = true) }
        viewModelScope.launch {
            val result = action(chat)
            result.report()
            _state.update { it.copy(changing = false, closed = closes && result is Outcome.Success) }
        }
    }

    private fun Outcome<Unit>.report() {
        if (this is Outcome.Failure) _state.update { it.copy(actionError = error) }
    }

    override fun onCleared() = stopTyping()

    private companion object {
        const val TYPING_EVERY = 3_000L
    }
}

/** People matching what's typed, or those you follow before that. */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
internal fun StateFlow<String>.people(people: PeopleRepository, accounts: AccountRepository): Flow<PagingData<User>> =
    map { it.trim() }
        .debounce { if (it.isEmpty()) 0L else 350L }
        .distinctUntilChanged()
        .flatMapLatest { query ->
            if (query.isNotEmpty()) {
                people.search(query)
            } else {
                flow {
                    val me = accounts.account.filterNotNull().first()
                    emitAll(people.people(PeopleList.FOLLOWING, me.username))
                }
            }
        }

data class NewChatState(
    val chosen: List<User> = emptyList(),
    val title: String = "",
    val creating: Boolean = false,
    val error: AppError? = null,
    /** Where to go: the chat is there. */
    val chatId: String? = null,
) {
    val isGroup get() = chosen.size > 1
    val canCreate get() = chosen.isNotEmpty() && (!isGroup || title.isNotBlank()) && !creating
}

@HiltViewModel
class NewChatViewModel @Inject constructor(
    private val chats: ChatRepository,
    people: PeopleRepository,
    accounts: AccountRepository,
) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()
    val results = _query.people(people, accounts).cachedIn(viewModelScope)

    /** You can't chat with yourself. */
    val myId = accounts.account.map { it?.id }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _state = MutableStateFlow(NewChatState())
    val state: StateFlow<NewChatState> = _state.asStateFlow()

    fun onQuery(value: String) {
        _query.value = value.take(MAX_QUERY)
    }

    fun toggle(user: User) = _state.update { state ->
        val without = state.chosen.filter { it.id != user.id }
        val chosen = if (without.size < state.chosen.size) without else (state.chosen + user).take(MAX_PEOPLE)
        state.copy(chosen = chosen, error = null)
    }

    fun onTitle(value: String) = _state.update { it.copy(title = value.take(ChatRepository.MAX_TITLE), error = null) }

    fun create() {
        val form = _state.value
        if (!form.canCreate) return
        _state.update { it.copy(creating = true, error = null) }
        viewModelScope.launch {
            val names = form.chosen.map { it.username }
            when (val result = if (form.isGroup) chats.createGroup(form.title, names) else chats.start(names.single())) {
                is Outcome.Success -> _state.update { it.copy(chatId = result.data) }
                is Outcome.Failure -> _state.update { it.copy(creating = false, error = result.error) }
            }
        }
    }

    private companion object {
        /** With you, 64. */
        const val MAX_PEOPLE = 63
    }
}

enum class Delivery { SENDING, SENT }

data class SendPostState(
    /** By chat id or username. */
    val deliveries: Map<String, Delivery> = emptyMap(),
    val error: AppError? = null,
)

@HiltViewModel
class SendPostViewModel(
    private val postId: String,
    private val chats: ChatRepository,
    people: PeopleRepository,
    accounts: AccountRepository,
) : ViewModel() {

    @Inject constructor(
        handle: SavedStateHandle,
        chats: ChatRepository,
        people: PeopleRepository,
        accounts: AccountRepository,
    ) : this(handle.toRoute<SendPostRoute>().postId, chats, people, accounts)

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()
    val results = _query.people(people, accounts).cachedIn(viewModelScope)
    val myId = accounts.account.map { it?.id }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Your latest chats, without searching. */
    val recent: StateFlow<List<Chat>> = combine(chats.chats(ChatBox.INBOX), _query) { list, query ->
        if (query.isBlank()) list.chats.filter { it.isGroup || it.person != null }.take(RECENT) else emptyList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _state = MutableStateFlow(SendPostState())
    val state: StateFlow<SendPostState> = _state.asStateFlow()

    /** One for each person or chat, so trying again never sends it twice. */
    private val clientIds = mutableMapOf<String, String>()

    init {
        viewModelScope.launch { chats.refresh(ChatBox.INBOX) }
    }

    fun onQuery(value: String) {
        _query.value = value.take(MAX_QUERY)
    }

    fun send(chat: Chat) = deliver(chat.person?.username ?: chat.id) { Outcome.Success(chat.id) }

    fun send(user: User) = deliver(user.username) { chats.start(user.username) }

    private fun deliver(key: String, chat: suspend () -> Outcome<String>) {
        if (key in _state.value.deliveries) return
        _state.update { it.copy(deliveries = it.deliveries + (key to Delivery.SENDING), error = null) }
        viewModelScope.launch {
            val clientId = clientIds.getOrPut(key) { UUID.randomUUID().toString() }
            val result = when (val found = chat()) {
                is Outcome.Success -> chats.sendPost(found.data, postId, clientId)
                is Outcome.Failure -> found
            }
            _state.update {
                when (result) {
                    is Outcome.Success -> it.copy(deliveries = it.deliveries + (key to Delivery.SENT))
                    is Outcome.Failure -> it.copy(deliveries = it.deliveries - key, error = result.error)
                }
            }
        }
    }

    fun errorShown() = _state.update { it.copy(error = null) }

    private companion object {
        const val RECENT = 8
    }
}

internal const val MAX_QUERY = 50
