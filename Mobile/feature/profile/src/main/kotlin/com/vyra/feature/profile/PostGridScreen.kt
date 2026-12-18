package com.vyra.feature.profile

import androidx.annotation.StringRes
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
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.Post
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.PostTile
import com.vyra.core.ui.RetryRow
import com.vyra.core.ui.appError

/** A page of this person's own with a grid of posts, such as their archive, and [note] saying what it is. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PostGridScreen(
    posts: LazyPagingItems<Post>,
    @StringRes title: Int,
    @StringRes note: Int,
    @StringRes emptyTitle: Int,
    @StringRes emptyBody: Int,
    onBack: () -> Unit,
    onPost: (String) -> Unit,
) {
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(title), fontWeight = FontWeight.Bold) },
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
                        stringResource(note),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                error != null -> item(key = "error", span = { GridItemSpan(maxLineSpan) }) { RetryRow(error, posts::retry) }
                refresh is LoadState.NotLoading && posts.loadState.append.endOfPaginationReached ->
                    item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                        ScreenMessage(stringResource(emptyTitle), stringResource(emptyBody))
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
