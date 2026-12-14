package com.vyra.core.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Post
import com.vyra.core.data.PostRepository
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
    fun delete(post: Post) = run { posts.delete(post.id) }
    fun errorShown() {
        _error.value = null
    }

    private fun run(action: suspend () -> Outcome<Unit>) {
        scope.launch { (action() as? Outcome.Failure)?.let { _error.value = it.error } }
    }
}

@Composable
fun ShowErrors(actions: PostActions, snackbar: SnackbarHostState) {
    val error by actions.error.collectAsStateWithLifecycle()
    val message = error?.text()
    LaunchedEffect(error) {
        if (message != null) {
            snackbar.showSnackbar(message)
            actions.errorShown()
        }
    }
}
