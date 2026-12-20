package com.vyra.core.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Post
import com.vyra.core.data.PostRepository
import com.vyra.core.data.ViewSource
import com.vyra.core.designsystem.text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the buttons on a post do, the same on every screen. A view model owns one. */
class PostActions(private val posts: PostRepository, private val scope: CoroutineScope) {
    private val _error = MutableStateFlow<AppError?>(null)
    val error: StateFlow<AppError?> = _error.asStateFlow()

    fun toggleLike(post: Post) = run { posts.setLiked(post.id, !post.isLiked) }
    fun toggleSave(post: Post) = run { posts.setSaved(post.id, !post.isSaved) }
    fun toggleRepost(post: Post) = run { posts.setReposted(post.id, !post.isReposted) }
    fun hide(post: Post) = run { posts.hide(post.id) }

    /** To call once the post was really seen, or the video in it played: see [ReportSeen]. Their own don't count. */
    fun viewed(post: Post, source: ViewSource) {
        if (!post.isOwn) posts.viewed(post.id, source)
    }

    fun delete(post: Post) = run { posts.delete(post.id) }

    private val _archived = MutableStateFlow<Boolean?>(null)

    /** Set once a post was put in the archive (true) or taken out of it, until that has been said. */
    val archived: StateFlow<Boolean?> = _archived.asStateFlow()

    fun toggleArchive(post: Post) = run {
        posts.setArchived(post.id, !post.isArchived).also { if (it is Outcome.Success) _archived.value = !post.isArchived }
    }

    fun errorShown() {
        _error.value = null
    }

    fun archivedShown() {
        _archived.value = null
    }

    private fun run(action: suspend () -> Outcome<Unit>) {
        scope.launch { (action() as? Outcome.Failure)?.let { _error.value = it.error } }
    }
}

/** Says what went wrong, and that a post went into the archive, as it just disappears from a feed. */
@Composable
fun ShowErrors(actions: PostActions, snackbar: SnackbarHostState) {
    val archived by actions.archived.collectAsStateWithLifecycle()
    val notice = archived?.let { stringResource(if (it) R.string.archived_notice else R.string.unarchived_notice) }
    LaunchedEffect(archived) {
        if (notice != null) {
            snackbar.showSnackbar(notice)
            actions.archivedShown()
        }
    }
    val error by actions.error.collectAsStateWithLifecycle()
    val message = error?.text()
    LaunchedEffect(error) {
        if (message != null) {
            snackbar.showSnackbar(message)
            actions.errorShown()
        }
    }
}
