package com.vyra.feature.reels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.Post
import com.vyra.core.data.PostRepository
import com.vyra.core.data.PostTool
import com.vyra.core.data.PostToolsRepository
import com.vyra.core.data.ViewSource
import com.vyra.core.data.ShareChannel
import com.vyra.core.data.ToolAccess
import com.vyra.core.ui.PostActions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ReelsViewModel @Inject constructor(
    private val posts: PostRepository,
    private val people: PeopleRepository,
    private val tools: PostToolsRepository,
) : ViewModel() {
    val actions = PostActions(posts, viewModelScope)
    val reels: Flow<PagingData<Post>> = posts.reels().cachedIn(viewModelScope)

    /** Ids of people followed from here, so the button goes away on all their reels at once. */
    private val _followed = MutableStateFlow(emptySet<String>())
    val followed: StateFlow<Set<String>> = _followed.asStateFlow()

    private val _followError = MutableStateFlow<AppError?>(null)
    val followError: StateFlow<AppError?> = _followError.asStateFlow()

    fun follow(post: Post) {
        val author = post.author
        if (author.id in _followed.value) return
        _followed.update { it + author.id }
        viewModelScope.launch {
            val result = people.setFollowing(author.username, follow = true)
            if (result is Outcome.Failure) {
                _followed.update { it - author.id }
                _followError.value = result.error
            }
        }
    }

    fun followErrorShown() {
        _followError.value = null
    }

    fun viewed(post: Post) = posts.viewed(post.id, ViewSource.REELS)

    /** The link to a video ends after a while. A fresh copy of the post brings a new one. */
    fun reload(post: Post, then: () -> Unit) {
        viewModelScope.launch {
            posts.refresh(post.id)
            then()
        }
    }

    private val _sheet = MutableStateFlow<Sheet?>(null)

    /** The long-press sheet, if open. */
    val sheet: StateFlow<Sheet?> = _sheet.asStateFlow()

    private val _translations = MutableStateFlow(emptyMap<String, Translation>())

    /** Captions translated on request, by post id. */
    val translations: StateFlow<Map<String, Translation>> = _translations.asStateFlow()

    private val _notice = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = _notice.asStateFlow()

    fun openSheet(post: Post) {
        _sheet.value = Sheet(post)
        if (post.isOwn) return // Nothing to ask: downloads and the rest are for other people's reels.
        loadTools(post)
    }

    fun retryTools() {
        _sheet.value?.let { loadTools(it.post) }
    }

    private fun loadTools(post: Post) {
        _sheet.update { it?.copy(failed = false) }
        viewModelScope.launch {
            val result = tools.tools(post.id)
            _sheet.update { sheet ->
                if (sheet?.post?.id != post.id) return@update sheet
                when (result) {
                    is Outcome.Success -> sheet.copy(tools = result.data)
                    is Outcome.Failure -> sheet.copy(failed = true)
                }
            }
        }
    }

    fun closeSheet() {
        _sheet.value = null
    }

    fun download(post: Post, audioOnly: Boolean) {
        closeSheet()
        viewModelScope.launch {
            _notice.value = when (val result = tools.download(post.id, audioOnly)) {
                is Outcome.Success -> Notice.Downloading(result.data, audioOnly)
                is Outcome.Failure -> Notice.Failed(result.error)
            }
        }
    }

    /** Gets the link, then [then] passes it on (Android's share sheet, or the clipboard). */
    fun share(post: Post, channel: ShareChannel, then: (String) -> Unit) {
        closeSheet()
        viewModelScope.launch {
            when (val result = tools.shareLink(post.id, channel)) {
                is Outcome.Success -> {
                    then(result.data)
                    if (channel == ShareChannel.COPY_LINK) _notice.value = Notice.LinkCopied
                }
                is Outcome.Failure -> _notice.value = Notice.Failed(result.error)
            }
        }
    }

    /** Translates the caption the first time; after that, switches between it and the original. */
    fun translate(post: Post) {
        closeSheet()
        val known = _translations.value[post.id]
        if (known?.text != null) {
            _translations.update { it + (post.id to known.copy(shown = !known.shown)) }
            return
        }
        if (known?.loading == true) return
        _translations.update { it + (post.id to Translation(loading = true)) }
        viewModelScope.launch {
            when (val result = tools.translateCaption(post.id)) {
                is Outcome.Success -> _translations.update { it + (post.id to Translation(result.data, shown = true)) }
                is Outcome.Failure -> {
                    _translations.update { it - post.id }
                    _notice.value = Notice.Failed(result.error)
                }
            }
        }
    }

    fun noticeShown() {
        _notice.value = null
    }

    data class Sheet(
        val post: Post,
        /** Null while loading. Your own reels never load any. */
        val tools: Map<PostTool, ToolAccess>? = null,
        val failed: Boolean = false,
    ) {
        fun access(tool: PostTool) = tools?.get(tool) ?: ToolAccess.HIDDEN
    }

    data class Translation(val text: String? = null, val shown: Boolean = false, val loading: Boolean = false)

    sealed interface Notice {
        data class Downloading(val files: Int, val audioOnly: Boolean) : Notice
        data object LinkCopied : Notice
        data class Failed(val error: AppError) : Notice
    }
}
