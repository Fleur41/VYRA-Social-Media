package com.vyra.feature.profile

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
        PostGrid(posts, emptyTitle, emptyBody, onClick = { onPost(it.id) }, Modifier.padding(padding)) { GridNote(stringResource(note)) }
    }
}

@Composable
internal fun GridNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** Posts three in a row under a [header]; with [selected], a tap ticks a post instead of opening it. */
@Composable
internal fun PostGrid(
    posts: LazyPagingItems<Post>,
    @StringRes emptyTitle: Int,
    @StringRes emptyBody: Int,
    onClick: (Post) -> Unit,
    modifier: Modifier = Modifier,
    selected: Set<String>? = null,
    header: @Composable () -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        val refresh = posts.loadState.refresh
        val error = refresh.appError
        when {
            posts.itemCount > 0 -> item(key = "note", span = { GridItemSpan(maxLineSpan) }) { header() }
            error != null -> item(key = "error", span = { GridItemSpan(maxLineSpan) }) { RetryRow(error, posts::retry) }
            refresh is LoadState.NotLoading && posts.loadState.append.endOfPaginationReached ->
                item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    ScreenMessage(stringResource(emptyTitle), stringResource(emptyBody))
                }
            else -> item(key = "loading", span = { GridItemSpan(maxLineSpan) }) { LoadingRow() }
        }
        items(posts.itemCount, key = posts.itemKey { it.id }) { index ->
            val post = posts[index] ?: return@items
            val ticked = selected?.contains(post.id)
            Box(Modifier.aspectRatio(3f / 4f).semantics(mergeDescendants = true) { if (ticked != null) this.selected = ticked }) {
                PostTile(post, onClick = { onClick(post) }, modifier = Modifier.fillMaxSize())
                if (ticked != null) Tick(ticked, Modifier.align(Alignment.BottomEnd).padding(6.dp))
            }
        }
        posts.loadState.append.appError?.let {
            item(key = "more-error", span = { GridItemSpan(maxLineSpan) }) { RetryRow(it, posts::retry) }
        }
    }
}

/** The round mark on things that can be picked. */
@Composable
internal fun Tick(on: Boolean, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(24.dp)
            .background(if (on) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.35f), CircleShape)
            .border(1.5.dp, Color.White, CircleShape),
    ) {
        if (on) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
    }
}
