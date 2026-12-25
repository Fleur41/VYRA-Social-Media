package com.vyra.feature.create

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Audience
import com.vyra.core.data.AuriTools
import com.vyra.core.data.Creation
import com.vyra.core.data.CreationKind
import com.vyra.core.data.Kept
import com.vyra.core.data.NewTag
import com.vyra.core.data.Outbox
import com.vyra.core.data.PhotoEncoder
import com.vyra.core.data.PostRepository
import com.vyra.core.data.User
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.util.UUID
import javax.inject.Inject

/** A new post, or the draft [draftId]. */
@Serializable
data class CreateRoute(val draftId: String = "")

data class Photo(
    val uri: String,
    val altText: String = "",
    /** Set once uploaded, so trying again doesn't upload it twice. */
    val mediaId: String? = null,
    /** The description the server has for the upload. */
    val savedAltText: String = "",
    /** AURI wrote the description and it hasn't been changed since. */
    val byAuri: Boolean = false,
)

/** Someone to tag, at a point (0–1) on the photo [photo], or on the whole post when there's none. */
data class TaggedPerson(
    val user: User,
    val photo: String? = null,
    val x: Float? = null,
    val y: Float? = null,
    /** Tagged already, but they haven't approved it yet. */
    val isPending: Boolean = false,
)

/** Tagging someone again moves them: each person is tagged once. */
internal fun List<TaggedPerson>.tagging(person: TaggedPerson): List<TaggedPerson> {
    val before = find { it.user.id == person.user.id }
    if (before == null && size >= CreateViewModel.MAX_TAGS) return this
    return filter { it != before } + person.copy(isPending = before?.isPending == true)
}

internal fun List<TaggedPerson>.toNewTags(photos: List<Photo>) = map { tag ->
    NewTag(tag.user.username, photos.find { it.uri == tag.photo }?.mediaId, tag.x, tag.y)
}

/** The one that [isIt] picks goes to place [to]; the others keep their order. */
internal fun <T> List<T>.moving(to: Int, isIt: (T) -> Boolean): List<T> {
    val moved = find(isIt) ?: return this
    return toMutableList().apply {
        remove(moved)
        add(to.coerceIn(0, size), moved)
    }
}

data class CreateState(
    val caption: String = "",
    val photos: List<Photo> = emptyList(),
    val audience: Audience = Audience.PUBLIC,
    val allowComments: Boolean = true,
    val allowDownloads: Boolean = false,
    val location: String = "",
    val tags: List<TaggedPerson> = emptyList(),
    /** The draft this was opened from, as it was saved. */
    val draft: Creation? = null,
    val keeping: Keeping = Keeping.NO,
    /** The photo AURI is describing. */
    val describing: String? = null,
    val problem: KeepProblem? = null,
    val error: AppError? = null,
) {
    val isEmpty get() = caption.isBlank() && photos.isEmpty()
    val canShare get() = !isEmpty && keeping == Keeping.NO && describing == null

    /** Whether leaving would lose something. */
    val hasChanges get() = if (draft == null) !isEmpty else toCreation(draft.id).differsFrom(draft)

    internal fun toCreation(id: String) = Creation(
        kind = CreationKind.POST,
        id = id,
        caption = caption,
        media = photos.map { it.toMedia() },
        audience = audience,
        allowComments = allowComments,
        allowDownloads = allowDownloads,
        location = location,
        tags = tags.map { it.toCreationTag() },
    )
}

/** Sharing only hands the post to the [Outbox], which uploads it in the background. */
@HiltViewModel
class CreateViewModel(
    route: CreateRoute,
    private val outbox: Outbox,
    private val posts: PostRepository,
    private val encoder: PhotoEncoder,
    private val tools: AuriTools,
) : ViewModel() {
    @Inject constructor(handle: SavedStateHandle, outbox: Outbox, posts: PostRepository, encoder: PhotoEncoder, tools: AuriTools) :
        this(handle.toRoute<CreateRoute>(), outbox, posts, encoder, tools)

    val isDraft = route.draftId.isNotEmpty()
    private val id = route.draftId.ifEmpty { UUID.randomUUID().toString() }
    private val _state = MutableStateFlow(CreateState())
    val state: StateFlow<CreateState> = _state.asStateFlow()

    init {
        if (isDraft) viewModelScope.launch { outbox.draft(id)?.let(::open) }
    }

    private fun open(draft: Creation) = _state.update {
        it.copy(
            caption = draft.caption,
            photos = draft.media.map { photo -> photo.toPhoto() },
            audience = draft.audience,
            allowComments = draft.allowComments,
            allowDownloads = draft.allowDownloads,
            location = draft.location,
            tags = draft.tags.map { tag -> tag.toTaggedPerson() },
            draft = draft,
        )
    }

    fun onCaption(value: String) = edit { it.copy(caption = value.take(MAX_CAPTION)) }

    fun onAudience(value: Audience) = edit { it.copy(audience = value) }

    fun onAllowComments(value: Boolean) = edit { it.copy(allowComments = value) }

    fun onAllowDownloads(value: Boolean) = edit { it.copy(allowDownloads = value) }

    fun onLocation(value: String) = edit { it.copy(location = value.take(MAX_LOCATION)) }

    fun tag(person: TaggedPerson) = edit { it.copy(tags = it.tags.tagging(person)) }

    fun untag(userId: String) = edit { state -> state.copy(tags = state.tags.filter { it.user.id != userId }) }

    fun addPhotos(uris: List<String>) = edit { state ->
        val new = uris.filter { uri -> state.photos.none { it.uri == uri } }.map { Photo(it) }
        state.copy(photos = (state.photos + new).take(MAX_PHOTOS))
    }

    fun removePhoto(uri: String) =
        edit { state ->
            // The people tagged on it go with it.
            state.copy(photos = state.photos.filter { it.uri != uri }, tags = state.tags.filter { it.photo != uri })
        }

    fun movePhoto(uri: String, to: Int) = edit { it.copy(photos = it.photos.moving(to) { photo -> photo.uri == uri }) }

    fun onAltText(uri: String, value: String) = edit { state ->
        state.copy(photos = state.photos.map { if (it.uri == uri) it.copy(altText = value.take(MAX_ALT_TEXT), byAuri = false) else it })
    }

    /** AURI looks at the photo, so it's uploaded first; the description is AURI's suggestion to check. */
    fun describe(uri: String) {
        val current = _state.value
        if (current.keeping != Keeping.NO || current.describing != null || current.photos.none { it.uri == uri }) return
        _state.update { it.copy(describing = uri, error = null, problem = null) }
        viewModelScope.launch {
            val id = current.photos.first { it.uri == uri }.let { photo -> photo.mediaId ?: upload(photo) }
            if (id != null) {
                when (val result = tools.altText(id)) {
                    is Outcome.Success -> setPhoto(uri) { it.copy(altText = result.data.take(MAX_ALT_TEXT), byAuri = true) }
                    is Outcome.Failure -> _state.update { it.copy(error = result.error) }
                }
            }
            _state.update { it.copy(describing = null) }
        }
    }

    fun share() {
        if (_state.value.canShare) keep(Keeping.TO_SHARE, outbox::share)
    }

    fun saveDraft() {
        if (_state.value.keeping == Keeping.NO) keep(Keeping.AS_DRAFT, outbox::saveDraft)
    }

    private fun keep(how: Keeping, keep: suspend (Creation) -> Kept) {
        _state.update { it.copy(keeping = how, error = null, problem = null) }
        viewModelScope.launch {
            val problem = keep(_state.value.toCreation(id)).problem
            _state.update { it.copy(keeping = if (problem == null) Keeping.DONE else Keeping.NO, problem = problem) }
        }
    }

    private suspend fun upload(photo: Photo): String? {
        val jpeg = encoder.encode(photo.uri)
        if (jpeg == null) {
            _state.update { it.copy(problem = KeepProblem.UNREADABLE) }
            return null
        }
        val altText = photo.altText.trim()
        return when (val result = posts.uploadPhoto(jpeg, altText)) {
            is Outcome.Success -> result.data.also { id -> setPhoto(photo.uri) { it.copy(mediaId = id, savedAltText = altText) } }
            is Outcome.Failure -> {
                _state.update { it.copy(error = result.error) }
                null
            }
        }
    }

    private fun setPhoto(uri: String, change: (Photo) -> Photo) =
        _state.update { state -> state.copy(photos = state.photos.map { if (it.uri == uri) change(it) else it }) }

    /** What's being kept can't change on the way. */
    private fun edit(change: (CreateState) -> CreateState) =
        _state.update { if (it.keeping != Keeping.NO) it else change(it).copy(error = null, problem = null) }

    companion object {
        const val MAX_PHOTOS = 10
        /** As on the server. */
        const val MAX_TAGS = 20
        const val MAX_CAPTION = 2200
        /** As on the server. */
        const val MAX_ALT_TEXT = 500
        /** As on the server (`Post.location_name`). */
        const val MAX_LOCATION = 80
    }
}
