package com.vyra.feature.posts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.CommentRepository
import com.vyra.core.data.Post
import com.vyra.core.data.PostRepository
import com.vyra.core.ui.PostActions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data class PostRoute(val id: String)

/** `post` is null while loading or when it's gone; [loading] tells them apart. */
data class PostState(val post: Post? = null, val loading: Boolean = true, val error: AppError? = null)

@HiltViewModel
class PostViewModel(
    private val id: String,
    private val posts: PostRepository,
    comments: CommentRepository,
    accounts: AccountRepository,
) : ViewModel() {

    @Inject constructor(
        handle: SavedStateHandle,
        posts: PostRepository,
        comments: CommentRepository,
        accounts: AccountRepository,
    ) : this(handle.toRoute<PostRoute>().id, posts, comments, accounts)

    val comments = CommentsController(id, comments, accounts, viewModelScope)

    val actions = PostActions(posts, viewModelScope)

    private val loading = MutableStateFlow(true)
    private val error = MutableStateFlow<AppError?>(null)
    val state: StateFlow<PostState> = combine(posts.post(id), loading, error, ::PostState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PostState())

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
}
