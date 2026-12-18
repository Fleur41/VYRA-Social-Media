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
data object ArchiveRoute

@HiltViewModel
class ArchiveViewModel @Inject constructor(posts: PostRepository) : ViewModel() {
    val posts = posts.archive().cachedIn(viewModelScope)
}

/** The posts this person took off their profile; opening one offers to put it back. */
@Composable
fun ArchiveScreen(onBack: () -> Unit, onPost: (String) -> Unit, viewModel: ArchiveViewModel = hiltViewModel()) {
    PostGridScreen(
        posts = viewModel.posts.collectAsLazyPagingItems(),
        title = R.string.archive_title,
        note = R.string.archive_note,
        emptyTitle = R.string.archive_none_title,
        emptyBody = R.string.archive_none_body,
        onBack = onBack,
        onPost = onPost,
    )
}
