package com.vyra.feature.create

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Audience
import com.vyra.core.data.PhotoEncoder
import com.vyra.core.data.PostRepository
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
)

data class CreateState(
    val caption: String = "",
    val photos: List<Photo> = emptyList(),
    val audience: Audience = Audience.PUBLIC,
    val allowComments: Boolean = true,
    val sharing: Boolean = false,
    /** The photo being uploaded, counted from 1. */
    val uploading: Int? = null,
    val unreadablePhoto: Boolean = false,
    val error: AppError? = null,
    val shared: Boolean = false,
) {
    val isEmpty get() = caption.isBlank() && photos.isEmpty()
    val canShare get() = !isEmpty && !sharing
}

@HiltViewModel
class CreateViewModel @Inject constructor(
    private val posts: PostRepository,
    private val encoder: PhotoEncoder,
) : ViewModel() {
    private val _state = MutableStateFlow(CreateState())
    val state: StateFlow<CreateState> = _state.asStateFlow()

    fun onCaption(value: String) = edit { it.copy(caption = value.take(MAX_CAPTION)) }

    fun onAudience(value: Audience) = edit { it.copy(audience = value) }

    fun onAllowComments(value: Boolean) = edit { it.copy(allowComments = value) }

    fun addPhotos(uris: List<String>) = edit { state ->
        val new = uris.filter { uri -> state.photos.none { it.uri == uri } }.map { Photo(it) }
        state.copy(photos = (state.photos + new).take(MAX_PHOTOS))
    }

    fun removePhoto(uri: String) =
        edit { state -> state.copy(photos = state.photos.filter { it.uri != uri }, unreadablePhoto = false) }

    /** The description is sent with the photo, so changing it later means uploading again. */
    fun onAltText(uri: String, value: String) = edit { state ->
        state.copy(
            photos = state.photos.map {
                if (it.uri == uri) it.copy(altText = value.take(MAX_ALT_TEXT), mediaId = null) else it
            },
        )
    }

    fun share() {
        if (!_state.value.canShare) return
        _state.update { it.copy(sharing = true, error = null, unreadablePhoto = false) }
        viewModelScope.launch {
            val ids = uploadPhotos()
            if (ids != null) {
                val form = _state.value
                when (val result = posts.create(form.caption, ids, form.audience, form.allowComments)) {
                    is Outcome.Success -> _state.update { it.copy(shared = true) }
                    is Outcome.Failure -> _state.update { it.copy(error = result.error) }
                }
            }
            _state.update { it.copy(sharing = it.shared, uploading = null) }
        }
    }

    /** One at a time, in order. `null` when one fails; the ones already uploaded are kept. */
    private suspend fun uploadPhotos(): List<String>? = _state.value.photos.mapIndexed { index, photo ->
        photo.mediaId ?: run {
            _state.update { it.copy(uploading = index + 1) }
            val jpeg = encoder.encode(photo.uri)
            if (jpeg == null) {
                _state.update { it.copy(unreadablePhoto = true) }
                return null
            }
            when (val result = posts.uploadPhoto(jpeg, photo.altText.trim())) {
                is Outcome.Success -> result.data.also { id ->
                    _state.update { state ->
                        state.copy(photos = state.photos.map { if (it.uri == photo.uri) it.copy(mediaId = id) else it })
                    }
                }
                is Outcome.Failure -> {
                    _state.update { it.copy(error = result.error) }
                    return null
                }
            }
        }
    }

    /** What's being shared can't change on the way. */
    private fun edit(change: (CreateState) -> CreateState) =
        _state.update { if (it.sharing) it else change(it).copy(error = null) }

    companion object {
        const val MAX_PHOTOS = 10
        private const val MAX_CAPTION = 2200
        private const val MAX_ALT_TEXT = 500
    }
}
