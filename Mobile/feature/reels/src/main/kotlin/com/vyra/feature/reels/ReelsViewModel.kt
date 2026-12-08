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

    fun viewed(post: Post) = posts.reelViewed(post.id)

    /** The link to a video ends after a while. A fresh copy of the post brings a new one. */
    fun reload(post: Post, then: () -> Unit) {
        viewModelScope.launch {
            posts.refresh(post.id)
            then()
        }
    }
}
