package com.vyra.feature.chat

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.cachedIn
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Account
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.ChatRepository
import com.vyra.core.data.ChatThread
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.User
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ChatDetailsState(
    val loadError: AppError? = null,
    /** Renaming, removing someone, blocking, deleting or leaving. */
    val changing: Boolean = false,
    val error: AppError? = null,
    /** The chat is gone from here: you left, deleted it, or blocked or restricted the person. */
    val closed: Boolean = false,
)

/** A chat's details, for a person or a group. Admins can rename a group and add or remove people. */
@HiltViewModel
class ChatDetailsViewModel(
    private val chatId: String,
    private val chats: ChatRepository,
    private val people: PeopleRepository,
    accounts: AccountRepository,
) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, chats: ChatRepository, people: PeopleRepository, accounts: AccountRepository) :
        this(handle.toRoute<ChatDetailsRoute>().id, chats, people, accounts)

    val thread: StateFlow<ChatThread> =
        chats.thread(chatId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatThread())

    val me: StateFlow<Account?> = accounts.account.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _state = MutableStateFlow(ChatDetailsState())
    val state: StateFlow<ChatDetailsState> = _state.asStateFlow()

    init {
        // Who is in it may have changed since the chat was opened.
        retry()
    }

    fun retry() {
        _state.update { it.copy(loadError = null) }
        viewModelScope.launch {
            val opened = chats.open(chatId)
            if (opened is Outcome.Failure) _state.update { it.copy(loadError = opened.error) }
        }
    }

    fun rename(title: String) {
        if (title.isBlank() || title.trim() == thread.value.chat?.title) return
        change { chats.rename(chatId, title.take(ChatRepository.MAX_TITLE)) }
    }

    fun remove(user: User) = change { chats.removePerson(chatId, user.username) }

    fun setMuted(muted: Boolean) = change { chats.setMuted(chatId, muted) }

    /** Blocking also ends the chat here, as in the chat's own menu before. */
    fun block(user: User) = change(closes = true) { people.block(user.username) }

    /** The chat moves to requests, so it closes here. */
    fun restrict(user: User) = change(closes = true) { people.setRestricted(user.username, restrict = true) }

    /** Leaves a group, or deletes a chat with one person. */
    fun leave() = change(closes = true) { chats.leave(chatId) }

    fun errorShown() = _state.update { it.copy(error = null) }

    private fun change(closes: Boolean = false, action: suspend () -> Outcome<Unit>) {
        if (_state.value.changing) return
        _state.update { it.copy(changing = true, error = null) }
        viewModelScope.launch {
            val result = action()
            _state.update {
                it.copy(
                    changing = false,
                    error = (result as? Outcome.Failure)?.error,
                    closed = closes && result is Outcome.Success,
                )
            }
        }
    }
}

data class AddPeopleState(
    val chosen: List<User> = emptyList(),
    val adding: Boolean = false,
    val error: AppError? = null,
    val done: Boolean = false,
)

@HiltViewModel
class AddPeopleViewModel(
    private val chatId: String,
    private val chats: ChatRepository,
    people: PeopleRepository,
    accounts: AccountRepository,
) : ViewModel() {

    @Inject constructor(
        handle: SavedStateHandle,
        chats: ChatRepository,
        people: PeopleRepository,
        accounts: AccountRepository,
    ) : this(handle.toRoute<AddPeopleRoute>().id, chats, people, accounts)

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()
    val results = _query.people(people, accounts).cachedIn(viewModelScope)

    val thread: StateFlow<ChatThread> =
        chats.thread(chatId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatThread())
    val myId = accounts.account.map { it?.id }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _state = MutableStateFlow(AddPeopleState())
    val state: StateFlow<AddPeopleState> = _state.asStateFlow()

    /** How many more fit, with those already chosen. */
    val room: Int
        get() = ChatRepository.MAX_GROUP - 1 - (thread.value.chat?.others?.size ?: 0) - _state.value.chosen.size

    fun onQuery(value: String) {
        _query.value = value.take(MAX_QUERY)
    }

    fun toggle(user: User) = _state.update { state ->
        val without = state.chosen.filter { it.id != user.id }
        val chosen = when {
            without.size < state.chosen.size -> without
            room > 0 -> state.chosen + user
            else -> state.chosen
        }
        state.copy(chosen = chosen, error = null)
    }

    fun add() {
        val form = _state.value
        if (form.chosen.isEmpty() || form.adding) return
        _state.update { it.copy(adding = true, error = null) }
        viewModelScope.launch {
            when (val result = chats.addPeople(chatId, form.chosen.map { it.username })) {
                is Outcome.Success -> _state.update { it.copy(adding = false, done = true) }
                is Outcome.Failure -> _state.update { it.copy(adding = false, error = result.error) }
            }
        }
    }
}
