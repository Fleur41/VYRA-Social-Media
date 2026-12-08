package com.vyra.feature.posts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.Comment
import com.vyra.core.data.CommentRepository
import com.vyra.core.data.Post
import com.vyra.core.data.PostRepository
import com.vyra.core.ui.PostActions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data class PostRoute(val id: String)

/** `post` is null while loading or when it's gone; [loading] tells them apart. */
data class PostState(val post: Post? = null, val loading: Boolean = true, val error: AppError? = null)

data class ComposerState(
    val text: String = "",
    /** The comment being answered, and the thread the answer belongs to. */
    val replyTo: Comment? = null,
    val threadId: String? = null,
    val sending: Boolean = false,
    val error: AppError? = null,
) {
    val canSend get() = text.isNotBlank() && !sending
}

@HiltViewModel
class PostViewModel(
    private val id: String,
    private val posts: PostRepository,
    private val comments: CommentRepository,
    accounts: AccountRepository,
) : ViewModel() {

    @Inject constructor(
        handle: SavedStateHandle,
        posts: PostRepository,
        comments: CommentRepository,
        accounts: AccountRepository,
    ) : this(handle.toRoute<PostRoute>().id, posts, comments, accounts)

    /** To offer "Report" only on other people's comments. */
    val myId: StateFlow<String?> =
        accounts.account.map { it?.id }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val actions = PostActions(posts, viewModelScope)

    private val loading = MutableStateFlow(true)
    private val error = MutableStateFlow<AppError?>(null)
    val state: StateFlow<PostState> = combine(posts.post(id), loading, error, ::PostState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PostState())

    /** Goes up after a comment is added or deleted, to load the affected lists again. */
    private val version = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val commentList: Flow<PagingData<Comment>> =
        version.flatMapLatest { comments.comments(id) }.cachedIn(viewModelScope)

    /** Threads whose replies are open. Only these load them. */
    private val openThreads = MutableStateFlow(emptyMap<String, Flow<PagingData<Comment>>>())
    val threads = openThreads.asStateFlow()

    private val _composer = MutableStateFlow(ComposerState())
    val composer: StateFlow<ComposerState> = _composer.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        loading.value = true
        viewModelScope.launch {
            error.value = (posts.refresh(id) as? Outcome.Failure)?.error
            loading.value = false
        }
    }

    fun onText(value: String) = _composer.update { it.copy(text = value.take(MAX_COMMENT), error = null) }

    fun replyTo(comment: Comment, threadId: String) = _composer.update { it.copy(replyTo = comment, threadId = threadId) }

    fun cancelReply() = _composer.update { it.copy(replyTo = null, threadId = null) }

    fun toggleThread(id: String) = openThreads.update { if (id in it) it - id else it + (id to loadThread(id)) }

    fun send() {
        val form = _composer.value
        if (!form.canSend) return
        _composer.update { it.copy(sending = true, error = null) }
        viewModelScope.launch {
            when (val result = comments.add(id, form.text, form.threadId)) {
                is Outcome.Success -> {
                    _composer.value = ComposerState()
                    reload(form.threadId)
                }
                is Outcome.Failure -> _composer.update { it.copy(sending = false, error = result.error) }
            }
        }
    }

    fun delete(comment: Comment, threadId: String?) {
        viewModelScope.launch {
            when (val result = comments.delete(id, comment)) {
                is Outcome.Success -> reload(threadId)
                is Outcome.Failure -> _composer.update { it.copy(error = result.error) }
            }
        }
    }

    private fun reload(threadId: String?) {
        version.update { it + 1 }
        if (threadId != null) openThreads.update { it + (threadId to loadThread(threadId)) }
    }

    private fun loadThread(id: String) = comments.replies(id).cachedIn(viewModelScope)

    private companion object {
        const val MAX_COMMENT = 1000
    }
}
