package com.vyra.feature.create

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Account
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.LocalVideo
import com.vyra.core.data.PhotoEncoder
import com.vyra.core.data.StoryDetails
import com.vyra.core.data.StoryRepository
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
import javax.inject.Inject

data class NewStoryState(
    val uri: String? = null,
    val isVideo: Boolean = false,
    val caption: String = "",
    val altText: String = "",
    /** Which of the two share buttons was tapped, so only that one spins. */
    val closeFriendsOnly: Boolean = false,
    val sharing: Boolean = false,
    /** From 0 to 1, for videos. */
    val uploaded: Float? = null,
    val unreadablePhoto: Boolean = false,
    val videoProblem: VideoProblem? = null,
    val error: AppError? = null,
    val shared: Boolean = false,
) {
    val canShare get() = uri != null && videoProblem == null && !sharing
}

@HiltViewModel
class NewStoryViewModel @Inject constructor(
    private val stories: StoryRepository,
    private val photos: PhotoEncoder,
    private val videos: VideoReader,
    accounts: AccountRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(NewStoryState())
    val state: StateFlow<NewStoryState> = _state.asStateFlow()

    /** For the "Your story" button. Without the close friends limit, a story is as public as the account. */
    val me: StateFlow<Account?> = accounts.account
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun onPicked(uri: String) {
        edit { it.copy(uri = uri, isVideo = videos.isVideo(uri), altText = "", unreadablePhoto = false, videoProblem = null) }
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
        val uri = form.uri
        if (uri == null || !form.canShare) return
        _state.update { it.copy(sharing = true, closeFriendsOnly = closeFriendsOnly, error = null, unreadablePhoto = false) }
        val details = StoryDetails(form.caption, form.altText, closeFriendsOnly)
        viewModelScope.launch {
            val result = if (form.isVideo) shareVideo(uri, details) else sharePhoto(uri, details)
            _state.update {
                it.copy(
                    sharing = result is Outcome.Success,
                    shared = result is Outcome.Success,
                    uploaded = null,
                    error = (result as? Outcome.Failure)?.error,
                )
            }
        }
    }

    /** `null` when the photo can't be read. */
    private suspend fun sharePhoto(uri: String, details: StoryDetails): Outcome<Unit>? {
        val jpeg = photos.encode(uri)
        if (jpeg == null) _state.update { it.copy(unreadablePhoto = true) }
        return jpeg?.let { stories.sharePhoto(it, details) }
    }

    /** `null` when the video can't be shared. */
    private suspend fun shareVideo(uri: String, details: StoryDetails): Outcome<Unit>? {
        val video = videos.read(uri)
        val problem = video.problem(LocalVideo.MAX_STORY_SECONDS)
        if (video == null || problem != null) {
            _state.update { it.copy(videoProblem = problem) }
            return null
        }
        return stories.shareVideo(video, details) { sent -> _state.update { it.copy(uploaded = sent) } }
    }

    private fun edit(change: (NewStoryState) -> NewStoryState) =
        _state.update { if (it.sharing) it else change(it).copy(error = null) }

    private companion object {
        const val MAX_TEXT = 500
    }
}

internal fun LocalVideo?.problem(maxSeconds: Int) = if (this == null) VideoProblem.UNREADABLE else problem(maxSeconds)
