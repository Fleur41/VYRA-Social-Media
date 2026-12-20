package com.vyra.feature.posts

import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.Comment
import com.vyra.core.data.CommentLikes
import com.vyra.core.data.CommentRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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

/** Who is writing: to offer "Report" only on other people's comments, and for the photo by the box. */
data class Me(val id: String, val name: String, val photo: String?)

/** A post's comments, open reply threads and the box to write in; shared by the post's page and the sheet. */
class CommentsController(
    private val postId: String,
    private val comments: CommentRepository,
    accounts: AccountRepository,
    private val scope: CoroutineScope,
) {
    val me: StateFlow<Me?> = accounts.account
        .map { account -> account?.let { Me(it.id, it.displayName.ifBlank { it.username }, it.avatarUrl) } }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    /** Goes up after a comment is added or deleted, to load the affected lists again. */
    private val version = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val list: Flow<PagingData<Comment>> = version.flatMapLatest { comments.comments(postId) }.cachedIn(scope)

    /** Threads whose replies are open. Only these load them. */
    private val openThreads = MutableStateFlow(emptyMap<String, Flow<PagingData<Comment>>>())
    val threads = openThreads.asStateFlow()

    /** Hearts tapped here, shown at once over what the lists loaded until the server's answer replaces them. */
    private val _likes = MutableStateFlow(emptyMap<String, CommentLikes>())
    val likes: StateFlow<Map<String, CommentLikes>> = _likes.asStateFlow()

    // Taps are sent in order, so the last one decides what the server ends up with.
    private val taps = Mutex()

    private val _composer = MutableStateFlow(ComposerState())
    val composer: StateFlow<ComposerState> = _composer.asStateFlow()

    fun onText(value: String) = _composer.update { it.copy(text = value.take(MAX_COMMENT), error = null) }

    /** Adds an emoji where the text ends, as the quick row above the box does. */
    fun addEmoji(emoji: String) = onText(_composer.value.text + emoji)

    fun replyTo(comment: Comment, threadId: String) = _composer.update {
        // Like Instagram, the answer starts by naming who it answers.
        val mention = "@${comment.author.username} "
        it.copy(replyTo = comment, threadId = threadId, text = if (it.text.isBlank()) mention else it.text)
    }

    fun cancelReply() = _composer.update {
        it.copy(replyTo = null, threadId = null, text = if (it.text.trim() == "@${it.replyTo?.author?.username}") "" else it.text)
    }

    fun toggleThread(id: String) = openThreads.update { if (id in it) it - id else it + (id to loadThread(id)) }

    fun toggleLike(comment: Comment) {
        val before = _likes.value[comment.id] ?: CommentLikes(comment.isLiked, comment.likeCount)
        val after = CommentLikes(!before.liked, (before.count + if (before.liked) -1 else 1).coerceAtLeast(0))
        _likes.update { it + (comment.id to after) }
        scope.launch {
            taps.withLock {
                when (val result = comments.setLiked(comment.id, after.liked)) {
                    // Only if nothing was tapped since: a newer tap is on its way.
                    is Outcome.Success -> _likes.update {
                        if (it[comment.id] == after) it + (comment.id to result.data) else it
                    }
                    is Outcome.Failure -> {
                        _likes.update { if (it[comment.id] == after) it + (comment.id to before) else it }
                        _composer.update { it.copy(error = result.error) }
                    }
                }
            }
        }
    }

    fun send() {
        val form = _composer.value
        if (!form.canSend) return
        _composer.update { it.copy(sending = true, error = null) }
        scope.launch {
            when (val result = comments.add(postId, form.text, form.threadId)) {
                is Outcome.Success -> {
                    _composer.value = ComposerState()
                    reload(form.threadId)
                }
                is Outcome.Failure -> _composer.update { it.copy(sending = false, error = result.error) }
            }
        }
    }

    fun delete(comment: Comment, threadId: String?) {
        scope.launch {
            when (val result = comments.delete(postId, comment)) {
                is Outcome.Success -> reload(threadId)
                is Outcome.Failure -> _composer.update { it.copy(error = result.error) }
            }
        }
    }

    /** [threadId] is the comment it answers, if it's a reply. */
    fun approve(comment: Comment, threadId: String?) {
        scope.launch {
            when (val result = comments.approve(postId, comment)) {
                is Outcome.Success -> reload(threadId)
                is Outcome.Failure -> _composer.update { it.copy(error = result.error) }
            }
        }
    }

    private fun reload(threadId: String?) {
        version.update { it + 1 }
        if (threadId != null) openThreads.update { it + (threadId to loadThread(threadId)) }
    }

    private fun loadThread(id: String) = comments.replies(id).cachedIn(scope)

    private companion object {
        const val MAX_COMMENT = 1000
    }
}
