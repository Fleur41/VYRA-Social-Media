package com.vyra.feature.create

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Audience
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

/** What can be changed about a post. */
data class PostForm(
    val caption: String,
    val audience: Audience,
    val allowComments: Boolean,
    val allowDownloads: Boolean,
    val location: String,
    val tags: List<TaggedPerson>,
)

data class EditPostState(
    val post: Post? = null,
    /** The post's photos, to tag people on. */
    val photos: List<Photo> = emptyList(),
    /** As the server has it. */
    val saved: PostForm? = null,
    val form: PostForm? = null,
    val saving: Boolean = false,
    val done: Boolean = false,
    val error: AppError? = null,
) {
    val changes: PostChanges?
        get() {
            val old = saved ?: return null
            val new = form ?: return null
            val tags = new.tags.toNewTags(photos)
            val changes = PostChanges(
                caption = new.caption.trim().takeIf { it != old.caption.trim() },
                audience = new.audience.takeIf { it != old.audience },
                commentsEnabled = new.allowComments.takeIf { it != old.allowComments },
                allowDownloads = new.allowDownloads.takeIf { it != old.allowDownloads },
                location = new.location.trim().takeIf { it != old.location },
                tags = tags.takeIf { it.toSet() != old.tags.toNewTags(photos).toSet() },
            )
            return changes.takeIf { it != PostChanges() }
        }

    val canSave get() = !saving && changes != null && (form?.caption?.isNotBlank() == true || post?.media?.isNotEmpty() == true)
}

/** Edits a shared post or reel. It's loaded fresh, so nothing changed elsewhere is put back by accident. */
@HiltViewModel
class EditPostViewModel(
    private val id: String,
    private val posts: PostRepository,
    private val tags: TagRepository,
) : ViewModel() {
    @Inject constructor(handle: SavedStateHandle, posts: PostRepository, tags: TagRepository) :
        this(handle.toRoute<EditPostRoute>().id, posts, tags)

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
            val photos = post.media.filter { !it.isVideo }.mapNotNull { media ->
                media.imageUrl?.let { Photo(it, media.altText, media.id, media.altText) }
            }
            val form = PostForm(
                caption = post.caption,
                audience = post.audience,
                allowComments = post.commentsEnabled,
                allowDownloads = post.allowDownloads,
                location = post.location,
                tags = people.data.map { tag ->
                    val photo = photos.find { it.mediaId == tag.mediaId }?.uri
                    TaggedPerson(tag.user, photo, tag.x, tag.y, tag.isPending)
                },
            )
            _state.update { it.copy(post = post, photos = photos, saved = form, form = form) }
        }
    }

    fun onCaption(value: String) = edit { it.copy(caption = value.take(CreateViewModel.MAX_CAPTION)) }

    fun onAudience(value: Audience) = edit { it.copy(audience = value) }

    fun onAllowComments(value: Boolean) = edit { it.copy(allowComments = value) }

    fun onAllowDownloads(value: Boolean) = edit { it.copy(allowDownloads = value) }

    fun onLocation(value: String) = edit { it.copy(location = value.take(CreateViewModel.MAX_LOCATION)) }

    fun tag(person: TaggedPerson) = edit { it.copy(tags = it.tags.tagging(person)) }

    fun untag(userId: String) = edit { form -> form.copy(tags = form.tags.filter { it.user.id != userId }) }

    fun save() {
        val current = _state.value
        val changes = current.changes ?: return
        if (!current.canSave) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            when (val result = posts.edit(id, changes)) {
                is Outcome.Success -> _state.update { it.copy(done = true) }
                is Outcome.Failure -> _state.update { it.copy(saving = false, error = result.error) }
            }
        }
    }

    /** What's being saved can't change on the way. */
    private fun edit(change: (PostForm) -> PostForm) =
        _state.update { if (it.saving || it.form == null) it else it.copy(form = change(it.form), error = null) }
}
