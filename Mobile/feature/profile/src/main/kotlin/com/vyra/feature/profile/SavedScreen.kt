package com.vyra.feature.profile

import androidx.compose.runtime.Composable
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import com.vyra.core.data.PostRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data object SavedRoute

@HiltViewModel
class SavedViewModel @Inject constructor(posts: PostRepository) : ViewModel() {
    val posts = posts.saved().cachedIn(viewModelScope)
}

/** The posts and reels this person saved with the bookmark button. */
@Composable
fun SavedScreen(onBack: () -> Unit, onPost: (String) -> Unit, viewModel: SavedViewModel = hiltViewModel()) {
    PostGridScreen(
        posts = viewModel.posts.collectAsLazyPagingItems(),
        title = R.string.saved_posts_title,
        note = R.string.saved_posts_note,
        emptyTitle = R.string.saved_posts_none_title,
        emptyBody = R.string.saved_posts_none_body,
        onBack = onBack,
        onPost = onPost,
    )
}
