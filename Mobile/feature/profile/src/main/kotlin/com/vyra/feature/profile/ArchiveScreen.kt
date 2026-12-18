package com.vyra.feature.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.LoadState
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.PostRepository
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.PostTile
import com.vyra.core.ui.RetryRow
import com.vyra.core.ui.appError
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
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveScreen(onBack: () -> Unit, onPost: (String) -> Unit, viewModel: ArchiveViewModel = hiltViewModel()) {
    val posts = viewModel.posts.collectAsLazyPagingItems()
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.archive_title), fontWeight = FontWeight.Bold) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            val refresh = posts.loadState.refresh
            val error = refresh.appError
            when {
                posts.itemCount > 0 -> item(key = "note", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        stringResource(R.string.archive_note),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                error != null -> item(key = "error", span = { GridItemSpan(maxLineSpan) }) { RetryRow(error, posts::retry) }
                refresh is LoadState.NotLoading && posts.loadState.append.endOfPaginationReached ->
                    item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                        ScreenMessage(stringResource(R.string.archive_none_title), stringResource(R.string.archive_none_body))
                    }
                else -> item(key = "loading", span = { GridItemSpan(maxLineSpan) }) { LoadingRow() }
            }
            items(posts.itemCount, key = posts.itemKey { it.id }) { index ->
                posts[index]?.let { PostTile(it, onClick = { onPost(it.id) }, modifier = Modifier.aspectRatio(3f / 4f)) }
            }
            posts.loadState.append.appError?.let {
                item(key = "more-error", span = { GridItemSpan(maxLineSpan) }) { RetryRow(it, posts::retry) }
            }
        }
    }
}
