package com.vyra.feature.create

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Audience
import com.vyra.core.data.AuriTools
import com.vyra.core.data.NewTag
import com.vyra.core.data.PhotoEncoder
import com.vyra.core.data.PostOptions
import com.vyra.core.data.PostRepository
import com.vyra.core.data.User
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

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

data class CreateState(
    val caption: String = "",
    val photos: List<Photo> = emptyList(),
    val audience: Audience = Audience.PUBLIC,
    val allowComments: Boolean = true,
    val allowDownloads: Boolean = false,
    val location: String = "",
    val tags: List<TaggedPerson> = emptyList(),
    val sharing: Boolean = false,
    /** The photo being uploaded, counted from 1. */
    val uploading: Int? = null,
    /** The photo AURI is describing. */
    val describing: String? = null,
    val unreadablePhoto: Boolean = false,
    val error: AppError? = null,
    val shared: Boolean = false,
) {
    val isEmpty get() = caption.isBlank() && photos.isEmpty()
    val canShare get() = !isEmpty && !sharing && describing == null
}

@HiltViewModel
class CreateViewModel @Inject constructor(
    private val posts: PostRepository,
    private val encoder: PhotoEncoder,
    private val tools: AuriTools,
) : ViewModel() {
    private val _state = MutableStateFlow(CreateState())
    val state: StateFlow<CreateState> = _state.asStateFlow()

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
            state.copy(photos = state.photos.filter { it.uri != uri }, tags = state.tags.filter { it.photo != uri }, unreadablePhoto = false)
        }

    fun onAltText(uri: String, value: String) = edit { state ->
        state.copy(photos = state.photos.map { if (it.uri == uri) it.copy(altText = value.take(MAX_ALT_TEXT), byAuri = false) else it })
    }

    /** AURI looks at the photo, so it's uploaded first; the description is AURI's suggestion to check. */
    fun describe(uri: String) {
        val current = _state.value
        if (current.sharing || current.describing != null || current.photos.none { it.uri == uri }) return
        _state.update { it.copy(describing = uri, error = null, unreadablePhoto = false) }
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
        if (!_state.value.canShare) return
        _state.update { it.copy(sharing = true, error = null, unreadablePhoto = false) }
        viewModelScope.launch {
            val ids = uploadPhotos()
            if (ids != null) {
                val form = _state.value
                val options = PostOptions(form.audience, form.allowComments, form.allowDownloads, form.location, form.tags.toNewTags(form.photos))
                when (val result = posts.create(form.caption, ids, options)) {
                    is Outcome.Success -> _state.update { it.copy(shared = true) }
                    is Outcome.Failure -> _state.update { it.copy(error = result.error) }
                }
            }
            _state.update { it.copy(sharing = it.shared, uploading = null) }
        }
    }

    /**
     * One at a time, in order, and descriptions changed after uploading are saved. `null` when one fails;
     * the ones already uploaded are kept.
     */
    private suspend fun uploadPhotos(): List<String>? = _state.value.photos.mapIndexed { index, photo ->
        val id = photo.mediaId ?: run {
            _state.update { it.copy(uploading = index + 1) }
            upload(photo) ?: return null
        }
        val altText = photo.altText.trim()
        if (photo.mediaId != null && altText != photo.savedAltText) {
            when (val result = posts.describe(id, altText)) {
                is Outcome.Success -> setPhoto(photo.uri) { it.copy(savedAltText = altText) }
                is Outcome.Failure -> {
                    _state.update { it.copy(error = result.error) }
                    return null
                }
            }
        }
        id
    }

    private suspend fun upload(photo: Photo): String? {
        val jpeg = encoder.encode(photo.uri)
        if (jpeg == null) {
            _state.update { it.copy(unreadablePhoto = true) }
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

    /** What's being shared can't change on the way. */
    private fun edit(change: (CreateState) -> CreateState) =
        _state.update { if (it.sharing) it else change(it).copy(error = null) }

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
