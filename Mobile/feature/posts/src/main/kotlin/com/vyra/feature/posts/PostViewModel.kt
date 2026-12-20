package com.vyra.feature.posts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Post
import com.vyra.core.data.PostRepository
import com.vyra.core.data.ViewSource
import com.vyra.core.ui.PostActions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

/** A post, opened from [source]; with [comments], its comments open over it at once, as for a comment notification. */
@Serializable
data class PostRoute(val id: String, val comments: Boolean = false, val source: ViewSource = ViewSource.OTHER)

/** `post` is null while loading or when it's gone; [loading] tells them apart. */
data class PostState(val post: Post? = null, val loading: Boolean = true, val error: AppError? = null)

@HiltViewModel
class PostViewModel(
    private val route: PostRoute,
    private val posts: PostRepository,
) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, posts: PostRepository) : this(handle.toRoute<PostRoute>(), posts)

    val actions = PostActions(posts, viewModelScope)

    /** Whether the comments open by themselves the first time the screen is shown. */
    val openComments: Boolean get() = route.comments

    fun viewed(post: Post) = actions.viewed(post, route.source)

    private val loading = MutableStateFlow(true)
    private val error = MutableStateFlow<AppError?>(null)
    val state: StateFlow<PostState> = combine(posts.post(route.id), loading, error, ::PostState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PostState())

    /** The author's other posts, for "More from" under the post, once it's known whose it is. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val more: Flow<PagingData<Post>> = posts.post(route.id)
        .map { it?.author?.username }
        .filterNotNull()
        .distinctUntilChanged()
        .flatMapLatest { posts.postsOf(it) }
        .cachedIn(viewModelScope)

    init {
        refresh()
    }

    fun refresh() {
        loading.value = true
        viewModelScope.launch {
            error.value = (posts.refresh(route.id) as? Outcome.Failure)?.error
            loading.value = false
        }
    }
}
