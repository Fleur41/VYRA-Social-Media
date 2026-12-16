package com.vyra.feature.explore

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import com.vyra.core.data.PostRepository
import com.vyra.core.designsystem.BackButton
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.serialization.Serializable
import javax.inject.Inject

/** A hashtag's posts; [name] without its #. */
@Serializable
data class HashtagRoute(val name: String)

@HiltViewModel
class HashtagViewModel(val route: HashtagRoute, posts: PostRepository) : ViewModel() {
    @Inject constructor(handle: SavedStateHandle, posts: PostRepository) : this(handle.toRoute<HashtagRoute>(), posts)

    val posts = posts.hashtag(route.name).cachedIn(viewModelScope)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HashtagScreen(onBack: () -> Unit, onPost: (String) -> Unit, viewModel: HashtagViewModel = hiltViewModel()) {
    val posts = viewModel.posts.collectAsLazyPagingItems()
    val name = viewModel.route.name
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = { Text("#$name") }, navigationIcon = { BackButton(onBack) }) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            pagingStatus(posts) { Hint(stringResource(R.string.tag_empty, name)) }
            postGrid(posts, keyPrefix = "tag", compact = true, onPost = onPost)
            pagingFooter(posts)
        }
    }
}
