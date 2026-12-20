package com.vyra.feature.posts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Post
import com.vyra.core.data.PostInsights
import com.vyra.core.data.PostRepository
import com.vyra.core.data.PostToolsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

/** How one of the person's own posts or reels is doing. */
@Serializable
data class InsightsRoute(val postId: String)

data class InsightsState(val insights: PostInsights? = null, val error: AppError? = null)

@HiltViewModel
class InsightsViewModel(
    private val route: InsightsRoute,
    posts: PostRepository,
    private val tools: PostToolsRepository,
) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, posts: PostRepository, tools: PostToolsRepository) :
        this(handle.toRoute<InsightsRoute>(), posts, tools)

    /** The post itself, to show which one this is about. */
    val post: StateFlow<Post?> = posts.post(route.postId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _state = MutableStateFlow(InsightsState())
    val state: StateFlow<InsightsState> = _state.asStateFlow()

    /** Each time the page is shown. If that fails, the numbers it already has stay. */
    fun load() {
        _state.update { it.copy(error = null) }
        viewModelScope.launch {
            val result = tools.insights(route.postId)
            _state.update {
                when (result) {
                    is Outcome.Success -> InsightsState(result.data)
                    is Outcome.Failure -> it.copy(error = result.error)
                }
            }
        }
    }
}
