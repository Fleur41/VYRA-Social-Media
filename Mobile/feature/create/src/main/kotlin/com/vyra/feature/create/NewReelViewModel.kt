package com.vyra.feature.create

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Audience
import com.vyra.core.data.LocalVideo
import com.vyra.core.data.PostRepository
import com.vyra.core.data.VideoProblem
import com.vyra.core.data.VideoReader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NewReelState(
    val uri: String? = null,
    /** Set once uploaded, so trying again doesn't upload it twice. */
    val mediaId: String? = null,
    val caption: String = "",
    val audience: Audience = Audience.PUBLIC,
    val allowComments: Boolean = true,
    val sharing: Boolean = false,
    /** From 0 to 1. */
    val uploaded: Float? = null,
    val problem: VideoProblem? = null,
    val error: AppError? = null,
    val shared: Boolean = false,
) {
    val isEmpty get() = uri == null && caption.isBlank()
    val canShare get() = uri != null && problem == null && !sharing
}

@HiltViewModel
class NewReelViewModel @Inject constructor(
    private val posts: PostRepository,
    private val videos: VideoReader,
) : ViewModel() {
    private val _state = MutableStateFlow(NewReelState())
    val state: StateFlow<NewReelState> = _state.asStateFlow()

    fun onPicked(uri: String) {
        edit { it.copy(uri = uri, mediaId = null, problem = null) }
        viewModelScope.launch {
            val problem = videos.read(uri).problem(LocalVideo.MAX_REEL_SECONDS)
            _state.update { if (it.uri == uri) it.copy(problem = problem) else it }
        }
    }

    fun onCaption(value: String) = edit { it.copy(caption = value.take(MAX_CAPTION)) }

    fun onAudience(value: Audience) = edit { it.copy(audience = value) }

    fun onAllowComments(value: Boolean) = edit { it.copy(allowComments = value) }

    fun share() {
        val form = _state.value
        val uri = form.uri
        if (uri == null || !form.canShare) return
        _state.update { it.copy(sharing = true, error = null) }
        viewModelScope.launch {
            val result = (form.mediaId?.let { Outcome.Success(it) } ?: upload(uri))?.let { upload ->
                when (upload) {
                    is Outcome.Success -> posts.createReel(form.caption, upload.data, form.audience, form.allowComments)
                    is Outcome.Failure -> upload
                }
            }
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

    /** `null` when the video can't be shared. */
    private suspend fun upload(uri: String): Outcome<String>? {
        val video = videos.read(uri)
        val problem = video.problem(LocalVideo.MAX_REEL_SECONDS)
        if (video == null || problem != null) {
            _state.update { it.copy(problem = problem) }
            return null
        }
        return posts.uploadVideo(video) { sent -> _state.update { it.copy(uploaded = sent) } }.also { result ->
            if (result is Outcome.Success) _state.update { it.copy(mediaId = result.data) }
        }
    }

    private fun edit(change: (NewReelState) -> NewReelState) =
        _state.update { if (it.sharing) it else change(it).copy(error = null) }

    private companion object {
        const val MAX_CAPTION = 2200
    }
}
