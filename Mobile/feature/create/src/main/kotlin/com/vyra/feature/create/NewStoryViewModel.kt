package com.vyra.feature.create

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.vyra.core.data.Account
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.Creation
import com.vyra.core.data.CreationKind
import com.vyra.core.data.CreationMedia
import com.vyra.core.data.Kept
import com.vyra.core.data.LocalVideo
import com.vyra.core.data.Outbox
import com.vyra.core.data.VideoProblem
import com.vyra.core.data.VideoReader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.util.UUID
import javax.inject.Inject

/** A new story, or the draft [draftId]. */
@Serializable
data class NewStoryRoute(val draftId: String = "")

data class NewStoryState(
    val uri: String? = null,
    val isVideo: Boolean = false,
    val caption: String = "",
    val altText: String = "",
    /** Which of the two share buttons was tapped, so only that one spins. */
    val closeFriendsOnly: Boolean = false,
    /** The draft this was opened from, as it was saved. */
    val draft: Creation? = null,
    val keeping: Keeping = Keeping.NO,
    val problem: KeepProblem? = null,
    val videoProblem: VideoProblem? = null,
) {
    val canShare get() = uri != null && videoProblem == null && keeping == Keeping.NO

    val isEditable get() = keeping == Keeping.NO

    /** Whether leaving would lose something. */
    val hasChanges get() = if (draft == null) uri != null else toCreation(draft.id).differsFrom(draft)

    internal fun toCreation(id: String) = Creation(
        kind = CreationKind.STORY,
        id = id,
        caption = caption,
        media = listOfNotNull(uri?.let { CreationMedia(it, isVideo, altText) }),
        closeFriendsOnly = closeFriendsOnly,
    )
}

@HiltViewModel
class NewStoryViewModel(
    route: NewStoryRoute,
    private val outbox: Outbox,
    private val videos: VideoReader,
    accounts: AccountRepository,
) : ViewModel() {
    @Inject constructor(handle: SavedStateHandle, outbox: Outbox, videos: VideoReader, accounts: AccountRepository) :
        this(handle.toRoute<NewStoryRoute>(), outbox, videos, accounts)

    val isDraft = route.draftId.isNotEmpty()
    private val id = route.draftId.ifEmpty { UUID.randomUUID().toString() }
    private val _state = MutableStateFlow(NewStoryState())
    val state: StateFlow<NewStoryState> = _state.asStateFlow()

    /** For the "Your story" button. Without the close friends limit, a story is as public as the account. */
    val me: StateFlow<Account?> = accounts.account
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        if (isDraft) viewModelScope.launch { outbox.draft(id)?.let(::open) }
    }

    private fun open(draft: Creation) = _state.update {
        val media = draft.media.firstOrNull()
        it.copy(
            uri = media?.uri,
            isVideo = media?.isVideo == true,
            caption = draft.caption,
            altText = media?.altText.orEmpty(),
            closeFriendsOnly = draft.closeFriendsOnly,
            draft = draft,
        )
    }

    fun onPicked(uri: String) {
        edit { it.copy(uri = uri, isVideo = videos.isVideo(uri), altText = "", videoProblem = null) }
        if (!_state.value.isVideo) return
        viewModelScope.launch {
            val problem = videos.read(uri).problem(LocalVideo.MAX_STORY_SECONDS)
            _state.update { if (it.uri == uri) it.copy(videoProblem = problem) else it }
        }
    }

    fun onCaption(value: String) = edit { it.copy(caption = value.take(MAX_TEXT)) }

    fun onAltText(value: String) = edit { it.copy(altText = value.take(MAX_TEXT)) }

    /** Instagram's two buttons: to everyone who can see the account's stories, or to close friends only. */
    fun share(closeFriendsOnly: Boolean) {
        val form = _state.value
        if (form.uri == null || !form.canShare) return
        _state.update { it.copy(closeFriendsOnly = closeFriendsOnly) }
        keep(Keeping.TO_SHARE) {
            // Tapped before the check that starts with picking was done.
            val problem = if (form.isVideo) videos.read(form.uri).problem(LocalVideo.MAX_STORY_SECONDS) else null
            if (problem != null) {
                _state.update { it.copy(videoProblem = problem) }
                null
            } else {
                outbox.share(form.copy(closeFriendsOnly = closeFriendsOnly).toCreation(id))
            }
        }
    }

    fun saveDraft() {
        val form = _state.value
        if (form.canShare) keep(Keeping.AS_DRAFT) { outbox.saveDraft(form.toCreation(id)) }
    }

    /** [keep] answers `null` when the video can't be shared. */
    private fun keep(how: Keeping, keep: suspend () -> Kept?) {
        _state.update { it.copy(keeping = how, problem = null) }
        viewModelScope.launch {
            val kept = keep()
            _state.update { it.copy(keeping = if (kept == Kept.Done) Keeping.DONE else Keeping.NO, problem = kept?.problem) }
        }
    }

    /** What's being kept can't change on the way. */
    private fun edit(change: (NewStoryState) -> NewStoryState) =
        _state.update { if (it.keeping != Keeping.NO) it else change(it).copy(problem = null) }

    private companion object {
        const val MAX_TEXT = 500
    }
}

internal fun LocalVideo?.problem(maxSeconds: Int) = if (this == null) VideoProblem.UNREADABLE else problem(maxSeconds)
