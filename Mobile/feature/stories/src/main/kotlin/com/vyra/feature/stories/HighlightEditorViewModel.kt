package com.vyra.feature.stories

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.Story
import com.vyra.core.data.StoryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

/** A new highlight, starting with [storyId] if given, or the highlight [id] to change. */
@Serializable
data class HighlightEditorRoute(val id: String = "", val storyId: String = "")

data class HighlightEditorState(
    val title: String = "",
    /** In the order they'll play; the first is the cover. */
    val chosen: List<String> = emptyList(),
    /** Your stories from the last day. */
    val current: List<Story> = emptyList(),
    val loaded: Boolean = false,
    val loadError: AppError? = null,
    /** `null` until known. */
    val archiveOn: Boolean? = null,
    val saving: Boolean = false,
    val error: AppError? = null,
    val done: Boolean = false,
) {
    val canSave get() = title.isNotBlank() && chosen.isNotEmpty() && !saving
}

@HiltViewModel
class HighlightEditorViewModel(
    private val route: HighlightEditorRoute,
    private val stories: StoryRepository,
    private val accounts: AccountRepository,
) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, stories: StoryRepository, accounts: AccountRepository) :
        this(handle.toRoute<HighlightEditorRoute>(), stories, accounts)

    val isNew = route.id.isEmpty()

    private val _state = MutableStateFlow(HighlightEditorState(chosen = listOfNotNull(route.storyId.ifEmpty { null })))
    val state: StateFlow<HighlightEditorState> = _state.asStateFlow()

    // Starts again when the archive is turned on, so the stories it keeps from now show up.
    private val archiveVersion = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val archive: Flow<PagingData<Story>> = archiveVersion.flatMapLatest { stories.archive() }.cachedIn(viewModelScope)

    init {
        load()
    }

    fun retry() = load()

    private fun load() {
        _state.update { it.copy(loadError = null) }
        viewModelScope.launch {
            val me = accounts.account.filterNotNull().first().username
            val current = stories.stories(me)
            val existing = if (isNew) null else stories.highlight(route.id)
            val failure = (current as? Outcome.Failure ?: existing as? Outcome.Failure)?.error
            if (failure != null) {
                _state.update { it.copy(loadError = failure) }
                return@launch
            }
            _state.update { state ->
                val highlight = (existing as? Outcome.Success)?.data
                state.copy(
                    current = (current as Outcome.Success).data.reversed(),
                    title = highlight?.title ?: state.title,
                    chosen = highlight?.stories?.map { it.id } ?: state.chosen,
                    loaded = true,
                )
            }
        }
        viewModelScope.launch {
            val on = stories.isArchiveOn()
            if (on is Outcome.Success) _state.update { it.copy(archiveOn = on.data) }
        }
    }

    fun onTitle(value: String) = _state.update { it.copy(title = value.take(StoryRepository.MAX_HIGHLIGHT_TITLE), error = null) }

    /** Choosing again takes it out; the order is the order they were chosen in. */
    fun toggle(story: Story) = _state.update { state ->
        val chosen = when {
            story.id in state.chosen -> state.chosen - story.id
            state.chosen.size >= StoryRepository.MAX_HIGHLIGHT_STORIES -> state.chosen
            else -> state.chosen + story.id
        }
        state.copy(chosen = chosen, error = null)
    }

    fun setArchive(on: Boolean) {
        val before = _state.value.archiveOn
        _state.update { it.copy(archiveOn = on) }
        viewModelScope.launch {
            when (val result = stories.setArchive(on)) {
                is Outcome.Success -> archiveVersion.value++
                is Outcome.Failure -> _state.update { it.copy(archiveOn = before, error = result.error) }
            }
        }
    }

    fun save() {
        val form = _state.value
        if (!form.canSave) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val result = if (isNew) {
                stories.createHighlight(form.title, form.chosen)
            } else {
                stories.changeHighlight(route.id, form.title, form.chosen)
            }
            finish(result)
        }
    }

    fun delete() {
        if (isNew || _state.value.saving) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch { finish(stories.deleteHighlight(route.id)) }
    }

    private fun finish(result: Outcome<*>) = _state.update {
        when (result) {
            is Outcome.Success -> it.copy(saving = false, done = true)
            is Outcome.Failure -> it.copy(saving = false, error = result.error)
        }
    }
}
