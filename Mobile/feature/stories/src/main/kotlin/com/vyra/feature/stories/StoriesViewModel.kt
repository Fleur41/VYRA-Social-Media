package com.vyra.feature.stories

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Story
import com.vyra.core.data.StoryRepository
import com.vyra.core.data.StoryViewer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

/** Opens on [username]'s stories and goes on with the people after them on Home. */
@Serializable
data class StoriesRoute(val username: String)

data class StoriesState(
    /** One person's stories, oldest first. Empty while loading. */
    val stories: List<Story> = emptyList(),
    val index: Int = 0,
    /** Goes up to show the same story from its start. */
    val restarts: Int = 0,
    /** Nothing could be loaded. */
    val loadError: AppError? = null,
    /** Reacting or deleting failed; the story stays. */
    val actionError: AppError? = null,
    /** Goes up with every reply that was sent. */
    val replies: Int = 0,
    val replying: Boolean = false,
    val finished: Boolean = false,
) {
    val story get() = stories.getOrNull(index)
}

@HiltViewModel
class StoriesViewModel(username: String, private val repository: StoryRepository) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, repository: StoryRepository) :
        this(handle.toRoute<StoriesRoute>().username, repository)

    /** As it was on opening: watching changes the order on Home. */
    private val people: List<String> = repository.people.value.map { it.user.username }
        .let { if (username in it) it else listOf(username) }
    private var person = people.indexOf(username)
    private var loading: Job? = null
    private val seen = mutableSetOf<String>()

    private val _state = MutableStateFlow(StoriesState())
    val state: StateFlow<StoriesState> = _state.asStateFlow()

    init {
        load(step = 1)
    }

    fun retry() = load(step = 1)

    fun next() {
        val state = _state.value
        if (state.index < state.stories.lastIndex) show(state.index + 1) else nextPerson()
    }

    fun previous() {
        val state = _state.value
        if (state.index > 0) show(state.index - 1) else previousPerson()
    }

    fun nextPerson() = goTo(person + 1, step = 1)

    fun previousPerson() {
        if (person == 0) _state.update { it.copy(index = 0, restarts = it.restarts + 1) } else goTo(person - 1, step = -1)
    }

    /** Called once the photo or video is really on screen. */
    fun shown(story: Story) {
        if (story.isOwn || story.isSeen || !seen.add(story.id)) return
        viewModelScope.launch {
            // Seen again, or not counted: both are harmless, so nobody hears about a failure.
            if (repository.markSeen(story) is Outcome.Failure) seen.remove(story.id)
        }
    }

    /** Choosing the same reaction again takes it back. */
    fun react(story: Story, emoji: String) {
        val new = emoji.takeIf { it != story.reaction }
        change(story.id) { it.copy(reaction = new) }
        viewModelScope.launch {
            val result = repository.react(story.id, new)
            if (result is Outcome.Failure) {
                change(story.id) { if (it.reaction == new) it.copy(reaction = story.reaction) else it }
                _state.update { it.copy(actionError = result.error) }
            }
        }
    }

    /** Trying the same text again uses the same [clientId], so it's never sent twice. */
    fun reply(story: Story, text: String, clientId: String) {
        if (text.isBlank() || _state.value.replying) return
        _state.update { it.copy(replying = true) }
        viewModelScope.launch {
            val result = repository.reply(story.id, text, clientId)
            _state.update {
                it.copy(
                    replying = false,
                    replies = if (result is Outcome.Success) it.replies + 1 else it.replies,
                    actionError = (result as? Outcome.Failure)?.error,
                )
            }
        }
    }

    fun delete(story: Story) {
        viewModelScope.launch {
            when (val result = repository.delete(story.id)) {
                is Outcome.Success -> {
                    val left = _state.value.stories.filter { it.id != story.id }
                    if (left.isEmpty()) {
                        nextPerson()
                    } else {
                        _state.update { it.copy(stories = left, index = it.index.coerceAtMost(left.lastIndex)) }
                    }
                }
                is Outcome.Failure -> _state.update { it.copy(actionError = result.error) }
            }
        }
    }

    fun viewers(story: Story): Flow<PagingData<StoryViewer>> = repository.viewers(story.id).cachedIn(viewModelScope)

    fun errorShown() = _state.update { it.copy(actionError = null) }

    private fun show(index: Int) = _state.update { it.copy(index = index) }

    private fun goTo(index: Int, step: Int) {
        if (index !in people.indices) {
            _state.update { it.copy(finished = true) }
            return
        }
        person = index
        load(step)
    }

    /** People whose stories ended or were taken back meanwhile are passed over, in the direction of [step]. */
    private fun load(step: Int) {
        loading?.cancel()
        _state.value = StoriesState()
        loading = viewModelScope.launch {
            when (val result = repository.stories(people[person])) {
                is Outcome.Success -> if (result.data.isEmpty()) {
                    goTo(person + step, step)
                } else {
                    val start = result.data.indexOfFirst { !it.isSeen && it.id !in seen && !it.isOwn }.coerceAtLeast(0)
                    _state.value = StoriesState(stories = result.data, index = start)
                }
                is Outcome.Failure -> if ((result.error as? AppError.Api)?.status == 404) {
                    goTo(person + step, step)
                } else {
                    _state.update { it.copy(loadError = result.error) }
                }
            }
        }
    }

    private fun change(id: String, change: (Story) -> Story) =
        _state.update { state -> state.copy(stories = state.stories.map { if (it.id == id) change(it) else it }) }
}
