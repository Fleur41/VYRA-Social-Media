package com.vyra.feature.posts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.CommentRepository
import com.vyra.core.data.Post
import com.vyra.core.data.PostRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The comments sheet over Home and Reels, for one post. */
@HiltViewModel(assistedFactory = CommentsViewModel.Factory::class)
class CommentsViewModel @AssistedInject constructor(
    @Assisted postId: String,
    posts: PostRepository,
    comments: CommentRepository,
    accounts: AccountRepository,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(postId: String): CommentsViewModel
    }

    val comments = CommentsController(postId, comments, accounts, viewModelScope)

    /** Usually cached already by the feed it was opened from. */
    val post: StateFlow<Post?> = posts.post(postId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        // Whether comments are still allowed may have changed since the feed loaded.
        viewModelScope.launch { posts.refresh(postId) }
    }
}
