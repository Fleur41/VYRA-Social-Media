package com.vyra.feature.create

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Audience
import com.vyra.core.data.Creation
import com.vyra.core.data.CreationKind
import com.vyra.core.data.CreationMedia
import com.vyra.core.data.Kept
import com.vyra.core.data.LocalVideo
import com.vyra.core.data.Outbox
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
import java.util.UUID
import javax.inject.Inject

/** A new reel, or the draft [draftId]; with [soundId], one that uses another reel's sound. */
@Serializable
data class NewReelRoute(val soundId: String = "", val draftId: String = "")

data class NewReelState(
    val uri: String? = null,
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
    /** The draft this was opened from, as it was saved. */
    val draft: Creation? = null,
    val keeping: Keeping = Keeping.NO,
    val problem: VideoProblem? = null,
    val noRoom: Boolean = false,
) {
    val isEmpty get() = uri == null && caption.isBlank()
    val usesSound get() = soundId != null
    /** A sound that couldn't be loaded isn't sent: the reel shouldn't use something the person never saw. */
    val canShare get() = uri != null && problem == null && keeping == Keeping.NO && (soundId == null || sound != null)

    /** Whether leaving would lose something. */
    val hasChanges get() = if (draft == null) !isEmpty else toCreation(draft.id).differsFrom(draft)

    /** A video that can't be shared isn't worth keeping either. */
    val canSaveDraft get() = problem == null && keeping == Keeping.NO

    internal fun toCreation(id: String) = Creation(
        kind = CreationKind.REEL,
        id = id,
        caption = caption,
        // Uploaded already if sharing it was stopped halfway.
        media = listOfNotNull(uri?.let { uri -> draft?.media?.find { it.uri == uri } ?: CreationMedia(uri, isVideo = true) }),
        audience = audience,
        allowComments = allowComments,
        allowDownloads = allowDownloads,
        tags = tags.map { it.toCreationTag() },
        soundId = soundId,
        allowSoundReuse = allowSoundReuse,
    )
}

@HiltViewModel
class NewReelViewModel(
    route: NewReelRoute,
    private val outbox: Outbox,
    private val videos: VideoReader,
    private val sounds: SoundRepository,
) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, outbox: Outbox, videos: VideoReader, sounds: SoundRepository) :
        this(handle.toRoute<NewReelRoute>(), outbox, videos, sounds)

    val isDraft = route.draftId.isNotEmpty()
    private val id = route.draftId.ifEmpty { UUID.randomUUID().toString() }
    private val _state = MutableStateFlow(NewReelState(soundId = route.soundId.ifEmpty { null }))
    val state: StateFlow<NewReelState> = _state.asStateFlow()

    init {
        if (isDraft) viewModelScope.launch { outbox.draft(id)?.let(::open) } else loadSound()
    }

    private fun open(draft: Creation) {
        _state.update {
            it.copy(
                uri = draft.media.firstOrNull()?.uri,
                caption = draft.caption,
                audience = draft.audience,
                allowComments = draft.allowComments,
                allowDownloads = draft.allowDownloads,
                allowSoundReuse = draft.allowSoundReuse,
                tags = draft.tags.map { tag -> tag.toTaggedPerson() },
                soundId = draft.soundId,
                draft = draft,
            )
        }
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
        edit { it.copy(uri = uri, problem = null) }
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
        if (form.uri == null || !form.canShare) return
        keep(Keeping.TO_SHARE) {
            // Tapped before the check that starts with picking was done.
            val problem = videos.read(form.uri).problem(LocalVideo.MAX_REEL_SECONDS)
            if (problem == null) outbox.share(form.toCreation(id)) else null.also { _state.update { it.copy(problem = problem) } }
        }
    }

    fun saveDraft() {
        val form = _state.value
        if (form.canSaveDraft) keep(Keeping.AS_DRAFT) { outbox.saveDraft(form.toCreation(id)) }
    }

    /** [keep] answers `null` when the video can't be shared. */
    private fun keep(how: Keeping, keep: suspend () -> Kept?) {
        _state.update { it.copy(keeping = how, noRoom = false) }
        viewModelScope.launch {
            val kept = keep()
            _state.update {
                it.copy(
                    keeping = if (kept == Kept.Done) Keeping.DONE else Keeping.NO,
                    noRoom = kept == Kept.NoRoom,
                    problem = if (kept is Kept.Unreadable) VideoProblem.UNREADABLE else it.problem,
                )
            }
        }
    }

    /** What's being kept can't change on the way. */
    private fun edit(change: (NewReelState) -> NewReelState) =
        _state.update { if (it.keeping != Keeping.NO) it else change(it).copy(noRoom = false) }

    private companion object {
        const val MAX_CAPTION = 2200
    }
}
