package com.vyra.feature.create

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Audience
import com.vyra.core.data.AuriTools
import com.vyra.core.data.PhotoEncoder
import com.vyra.core.data.Post
import com.vyra.core.data.PostChanges
import com.vyra.core.data.PostRepository
import com.vyra.core.data.TagRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data class EditPostRoute(val id: String)

/** A photo or video of the post, or a photo to add to it. */
data class EditMedia(
    /** Its id, or where a new photo is on the phone. */
    val key: String,
    val image: String?,
    val isVideo: Boolean = false,
    val isNew: Boolean = false,
)

/** What can be changed about a post. */
data class PostForm(
    val caption: String,
    val audience: Audience,
    val allowComments: Boolean,
    val allowDownloads: Boolean,
    val location: String,
    val tags: List<TaggedPerson>,
    val media: List<EditMedia> = emptyList(),
    /** What screen readers say for each photo or video, by its key. */
    val altTexts: Map<String, String> = emptyMap(),
)

data class EditPostState(
    val post: Post? = null,
    /** The ids of new photos that are uploaded, by their key. Trying again doesn't upload them twice. */
    val uploaded: Map<String, String> = emptyMap(),
    /** As the server has it. */
    val saved: PostForm? = null,
    val form: PostForm? = null,
    /** The photo AURI is describing. */
    val describing: String? = null,
    /** Photos whose description AURI wrote and nobody has changed since. */
    val byAuri: Set<String> = emptySet(),
    val saving: Boolean = false,
    val done: Boolean = false,
    /** A new photo that can't be opened. */
    val unreadable: Boolean = false,
    val error: AppError? = null,
) {
    /** The photos as they are now, to tag people on. */
    val photos: List<Photo> get() = photosOf(form)

    /** A reel is its video, and a repost shows someone else's. */
    val canChangeMedia get() = post != null && !post.isReel && post.original == null

    val removesMedia get() = saved?.media.orEmpty().any { it !in form?.media.orEmpty() }

    /** New photos have no id until they're uploaded, which happens before the changes are sent. */
    val changes: PostChanges?
        get() {
            val old = saved ?: return null
            val new = form ?: return null
            val tags = new.tags.toNewTags(photos)
            val media = new.media.map { it.id }
            val changes = PostChanges(
                caption = new.caption.trim().takeIf { it != old.caption.trim() },
                audience = new.audience.takeIf { it != old.audience },
                commentsEnabled = new.allowComments.takeIf { it != old.allowComments },
                allowDownloads = new.allowDownloads.takeIf { it != old.allowDownloads },
                location = new.location.trim().takeIf { it != old.location },
                tags = tags.takeIf { it.toSet() != old.tags.toNewTags(photosOf(old)).toSet() },
                mediaIds = media.takeIf { it != old.media.map { item -> item.id } },
            )
            return changes.takeIf { it != PostChanges() }
        }

    /** Saved one by one: they belong to the photos, not to the post. New photos take theirs along when uploaded. */
    val newAltTexts: Map<String, String>
        get() = form?.media.orEmpty().filter { !it.isNew || it.key in uploaded }.associate { it.key to altText(it.key) }
            .filter { it.value != saved?.altTexts?.get(it.key).orEmpty() }

    internal fun altText(key: String) = form?.altTexts?.get(key).orEmpty().trim()

    internal val EditMedia.id get() = uploaded[key] ?: key

    private fun photosOf(form: PostForm?) = form?.media.orEmpty().filter { !it.isVideo && it.image != null }
        .map { Photo(it.image!!, form?.altTexts?.get(it.key).orEmpty(), it.id) }

    val hasChanges get() = changes != null || newAltTexts.isNotEmpty()

    val canSave get() = !saving && describing == null && hasChanges && (form?.caption?.isNotBlank() == true || form?.media?.isNotEmpty() == true)
}

/** Edits a shared post or reel. It's loaded fresh, so nothing changed elsewhere is put back by accident. */
@HiltViewModel
class EditPostViewModel(
    private val id: String,
    private val posts: PostRepository,
    private val tags: TagRepository,
    private val tools: AuriTools,
    private val encoder: PhotoEncoder,
) : ViewModel() {
    @Inject constructor(handle: SavedStateHandle, posts: PostRepository, tags: TagRepository, tools: AuriTools, encoder: PhotoEncoder) :
        this(handle.toRoute<EditPostRoute>().id, posts, tags, tools, encoder)

    private val _state = MutableStateFlow(EditPostState())
    val state: StateFlow<EditPostState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(error = null) }
        viewModelScope.launch {
            // Including people who haven't approved their tag: saving replaces the whole list.
            val tagged = async { tags.tagsOf(id) }
            val refreshed = posts.refresh(id)
            val people = tagged.await()
            val post = posts.post(id).first()
            val error = (refreshed as? Outcome.Failure)?.error ?: (people as? Outcome.Failure)?.error
            if (error != null || post == null || people !is Outcome.Success) {
                _state.update { it.copy(error = error ?: AppError.Unexpected) }
                return@launch
            }
            val form = PostForm(
                caption = post.caption,
                audience = post.audience,
                allowComments = post.commentsEnabled,
                allowDownloads = post.allowDownloads,
                location = post.location,
                tags = people.data.map { tag ->
                    val photo = post.media.find { it.id == tag.mediaId && !it.isVideo }?.imageUrl
                    TaggedPerson(tag.user, photo, tag.x, tag.y, tag.isPending)
                },
                media = post.media.map { EditMedia(it.id, it.imageUrl, it.isVideo) },
                altTexts = post.media.associate { it.id to it.altText },
            )
            _state.update { it.copy(post = post, saved = form, form = form) }
        }
    }

    fun onCaption(value: String) = edit { it.copy(caption = value.take(CreateViewModel.MAX_CAPTION)) }

    fun onAudience(value: Audience) = edit { it.copy(audience = value) }

    fun onAllowComments(value: Boolean) = edit { it.copy(allowComments = value) }

    fun onAllowDownloads(value: Boolean) = edit { it.copy(allowDownloads = value) }

    fun onLocation(value: String) = edit { it.copy(location = value.take(CreateViewModel.MAX_LOCATION)) }

    fun tag(person: TaggedPerson) = edit { it.copy(tags = it.tags.tagging(person)) }

    fun untag(userId: String) = edit { form -> form.copy(tags = form.tags.filter { it.user.id != userId }) }

    fun addPhotos(uris: List<String>) = editMedia { form ->
        val new = uris.distinct().filter { uri -> form.media.none { it.key == uri } }.map { EditMedia(it, it, isNew = true) }
        form.copy(media = (form.media + new).take(CreateViewModel.MAX_PHOTOS))
    }

    fun removeMedia(key: String) = editMedia { form ->
        val gone = form.media.find { it.key == key }
        // The people tagged on it go with it.
        form.copy(
            media = form.media.filter { it != gone },
            altTexts = form.altTexts - key,
            tags = form.tags.filter { it.photo == null || it.photo != gone?.image },
        )
    }

    fun moveMedia(key: String, to: Int) = editMedia { form -> form.copy(media = form.media.moving(to) { it.key == key }) }

    private fun editMedia(change: (PostForm) -> PostForm) {
        if (_state.value.canChangeMedia) edit(change)
    }

    fun onAltText(key: String, value: String) {
        edit { it.copy(altTexts = it.altTexts + (key to value.take(CreateViewModel.MAX_ALT_TEXT))) }
        _state.update { it.copy(byAuri = it.byAuri - key) }
    }

    /** The description is AURI's suggestion to check; nothing is saved until Save. */
    fun describe(key: String) {
        val current = _state.value
        if (current.form == null || current.saving || current.describing != null) return
        _state.update { it.copy(describing = key, error = null, unreadable = false) }
        viewModelScope.launch {
            // AURI looks at the photo, so a new one is uploaded first.
            val media = current.form.media.find { it.key == key }
            if (media != null && upload(media)) {
                when (val result = tools.altText(_state.value.uploaded[key] ?: key)) {
                    is Outcome.Success -> {
                        onAltText(key, result.data)
                        _state.update { it.copy(byAuri = it.byAuri + key) }
                    }
                    is Outcome.Failure -> _state.update { it.copy(error = result.error) }
                }
            }
            _state.update { it.copy(describing = null) }
        }
    }

    fun save() {
        val current = _state.value
        if (!current.canSave) return
        _state.update { it.copy(saving = true, error = null, unreadable = false) }
        viewModelScope.launch {
            if (!current.form?.media.orEmpty().all { upload(it) }) {
                _state.update { it.copy(saving = false) }
                return@launch
            }
            val ready = _state.value
            val error = saveAltTexts(ready) ?: when (val changes = ready.changes) {
                // Loads the post again, so its new descriptions show everywhere. They're saved even if this fails.
                null -> null.also { posts.refresh(id) }
                else -> (posts.edit(id, changes) as? Outcome.Failure)?.error
            }
            _state.update { if (error == null) it.copy(done = true) else it.copy(saving = false, error = error) }
        }
    }

    /** Stops at the first that fails; those before it are saved and not sent again. */
    private suspend fun saveAltTexts(ready: EditPostState): AppError? {
        for ((key, altText) in ready.newAltTexts) {
            val result = posts.describe(ready.uploaded[key] ?: key, altText)
            if (result is Outcome.Failure) return result.error
            setSavedAltText(key, altText)
        }
        return null
    }

    /** Whether the photo is on the server. What went wrong is in the state. */
    private suspend fun upload(media: EditMedia): Boolean {
        if (!media.isNew || media.key in _state.value.uploaded) return true
        val jpeg = encoder.encode(media.key)
        if (jpeg == null) {
            _state.update { it.copy(unreadable = true) }
            return false
        }
        val altText = _state.value.altText(media.key)
        return when (val result = posts.uploadPhoto(jpeg, altText)) {
            is Outcome.Success -> {
                _state.update { it.copy(uploaded = it.uploaded + (media.key to result.data)) }
                setSavedAltText(media.key, altText)
                true
            }
            is Outcome.Failure -> {
                _state.update { it.copy(error = result.error) }
                false
            }
        }
    }

    private fun setSavedAltText(key: String, altText: String) =
        _state.update { state -> state.copy(saved = state.saved?.let { it.copy(altTexts = it.altTexts + (key to altText)) }) }

    /** What's being saved can't change on the way. */
    private fun edit(change: (PostForm) -> PostForm) =
        _state.update { if (it.saving || it.form == null) it else it.copy(form = change(it.form), error = null, unreadable = false) }
}
