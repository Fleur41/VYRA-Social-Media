package com.vyra.feature.create

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Audience
import com.vyra.core.data.LocalVideo
import com.vyra.core.data.PostRepository
import com.vyra.core.data.ReelOptions
import com.vyra.core.data.Sound
import com.vyra.core.data.SoundRepository
import com.vyra.core.data.VideoProblem
import com.vyra.core.data.VideoReader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

/** A new reel; with [soundId], one that uses another reel's sound. */
@Serializable
data class NewReelRoute(val soundId: String = "")

data class NewReelState(
    val uri: String? = null,
    /** Set once uploaded, so trying again doesn't upload it twice. */
    val mediaId: String? = null,
    val caption: String = "",
    val audience: Audience = Audience.PUBLIC,
    val allowComments: Boolean = true,
    val allowDownloads: Boolean = false,
    val allowSoundReuse: Boolean = true,
    val tags: List<TaggedPerson> = emptyList(),
    /** The sound chosen from a sound's page, once loaded. */
    val sound: Sound? = null,
    /** Set while the chosen sound is loading, and kept if it can't be loaded. */
    val soundId: String? = null,
    val soundError: AppError? = null,
    val sharing: Boolean = false,
    /** From 0 to 1. */
    val uploaded: Float? = null,
    val problem: VideoProblem? = null,
    val error: AppError? = null,
    val shared: Boolean = false,
) {
    val isEmpty get() = uri == null && caption.isBlank()
    val usesSound get() = soundId != null
    /** A sound that couldn't be loaded isn't sent: the reel shouldn't use something the person never saw. */
    val canShare get() = uri != null && problem == null && !sharing && (soundId == null || sound != null)
}

@HiltViewModel
class NewReelViewModel(
    route: NewReelRoute,
    private val posts: PostRepository,
    private val videos: VideoReader,
    private val sounds: SoundRepository,
) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, posts: PostRepository, videos: VideoReader, sounds: SoundRepository) :
        this(handle.toRoute<NewReelRoute>(), posts, videos, sounds)

    private val _state = MutableStateFlow(NewReelState(soundId = route.soundId.ifEmpty { null }))
    val state: StateFlow<NewReelState> = _state.asStateFlow()

    init {
        loadSound()
    }

    fun loadSound() {
        val id = _state.value.soundId ?: return
        _state.update { it.copy(soundError = null) }
        viewModelScope.launch {
            when (val result = sounds.sound(id)) {
                is Outcome.Success -> _state.update { if (it.soundId == id) it.copy(sound = result.data) else it }
                is Outcome.Failure -> _state.update { if (it.soundId == id) it.copy(soundError = result.error) else it }
            }
        }
    }

    /** Back to the video's own sound. */
    fun removeSound() = edit { it.copy(sound = null, soundId = null, soundError = null) }

    fun onAllowDownloads(value: Boolean) = edit { it.copy(allowDownloads = value) }

    fun onAllowSoundReuse(value: Boolean) = edit { it.copy(allowSoundReuse = value) }

    fun onPicked(uri: String) {
        edit { it.copy(uri = uri, mediaId = null, problem = null) }
        viewModelScope.launch {
            val problem = videos.read(uri).problem(LocalVideo.MAX_REEL_SECONDS)
            _state.update { if (it.uri == uri) it.copy(problem = problem) else it }
        }
    }

    fun onCaption(value: String) = edit { it.copy(caption = value.take(MAX_CAPTION)) }

    fun onAudience(value: Audience) = edit { it.copy(audience = value) }

    fun tag(person: TaggedPerson) = edit { it.copy(tags = it.tags.tagging(person)) }

    fun untag(userId: String) = edit { state -> state.copy(tags = state.tags.filter { it.user.id != userId }) }

    fun onAllowComments(value: Boolean) = edit { it.copy(allowComments = value) }

    fun share() {
        val form = _state.value
        val uri = form.uri
        if (uri == null || !form.canShare) return
        _state.update { it.copy(sharing = true, error = null) }
        viewModelScope.launch {
            val result = (form.mediaId?.let { Outcome.Success(it) } ?: upload(uri))?.let { upload ->
                when (upload) {
                    is Outcome.Success -> posts.createReel(form.caption, upload.data, form.options())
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

    private fun NewReelState.options() = ReelOptions(
        audience = audience,
        commentsEnabled = allowComments,
        allowDownloads = allowDownloads,
        soundId = sound?.id,
        allowSoundReuse = allowSoundReuse,
        tags = tags.toNewTags(photos = emptyList()),
    )

    private fun edit(change: (NewReelState) -> NewReelState) =
        _state.update { if (it.sharing) it else change(it).copy(error = null) }

    private companion object {
        const val MAX_CAPTION = 2200
    }
}
