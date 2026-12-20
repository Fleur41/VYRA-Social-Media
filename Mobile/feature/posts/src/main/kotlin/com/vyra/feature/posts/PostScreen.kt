package com.vyra.feature.posts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import com.vyra.core.common.AppError
import com.vyra.core.data.Comment
import com.vyra.core.data.Post
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.POST_CONTENT
import com.vyra.core.ui.PostCard
import com.vyra.core.ui.PostTile
import com.vyra.core.ui.ReportSeen
import com.vyra.core.ui.RetryRow
import com.vyra.core.ui.ShowErrors

/** How many of the author's other posts show under the post. */
private const val MORE_COUNT = 9

/**
 * One post, as Instagram shows it: whose it is above the title, the post, and the author's other posts under it.
 * The comments open in the same sheet as in the feed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostScreen(
    onBack: () -> Unit,
    onUser: (String) -> Unit,
    onPost: (String) -> Unit,
    onReportPost: (Post) -> Unit,
    onSendPost: (Post) -> Unit,
    onEditPost: (Post) -> Unit,
    onInsights: (Post) -> Unit,
    onReportComment: (Comment) -> Unit,
    viewModel: PostViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val more = viewModel.more.collectAsLazyPagingItems()
    val snackbar = remember { SnackbarHostState() }
    ShowErrors(viewModel.actions, snackbar)
    // Saved, so the sheet a comment notification opened doesn't come back after it was closed.
    var showComments by rememberSaveable { mutableStateOf(viewModel.openComments) }

    val post = state.post
    val list = rememberLazyListState()
    // A reel only counts once it plays.
    ReportSeen(list) { if (post != null && !post.isReel) viewModel.viewed(post) }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        post?.let {
                            Text(
                                it.author.username,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(stringResource(R.string.post), fontWeight = FontWeight.Bold)
                    }
                },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        val error = state.error
        when {
            post != null -> LazyColumn(Modifier.fillMaxSize().padding(padding), list) {
                item(key = post.id, contentType = POST_CONTENT) {
                    PostCard(
                        post = post,
                        actions = viewModel.actions,
                        onUser = onUser,
                        onComments = { showComments = true },
                        onOpen = null,
                        onReport = onReportPost,
                        onSend = onSendPost,
                        onEdit = onEditPost,
                        onInsights = onInsights,
                        onPlayed = { viewModel.viewed(post) },
                    )
                    post.original?.let { original ->
                        TextButton(onClick = { onPost(original.id) }, Modifier.padding(horizontal = 8.dp)) {
                            Text("@${original.author.username}")
                        }
                    }
                }
                moreFrom(post, more, onPost)
            }
            state.loading -> LoadingRow(Modifier.padding(padding))
            error != null && (error as? AppError.Api)?.status != 404 ->
                RetryRow(error, viewModel::refresh, Modifier.padding(padding))
            else -> ScreenMessage(
                stringResource(R.string.post_gone_title),
                stringResource(R.string.post_gone_body),
                Modifier.padding(padding),
            )
        }
    }
    if (showComments && post != null) {
        CommentsSheet(
            postId = post.id,
            onDismiss = { showComments = false },
            onUser = onUser,
            onReport = onReportComment,
        )
    }
}

/** "More from username": a few of the author's other posts, three to a row, as on Instagram. */
private fun LazyListScope.moreFrom(post: Post, more: LazyPagingItems<Post>, onPost: (String) -> Unit) {
    // Reading an item asks for it, so this loads the first page by itself; one more covers the post itself.
    val others = (0 until minOf(more.itemCount, MORE_COUNT + 1))
        .mapNotNull { more[it] }
        .filter { it.id != post.id }
        .take(MORE_COUNT)
    if (others.isEmpty()) return
    item(key = "more-title") {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text(
            stringResource(R.string.more_from, post.author.username),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(16.dp).semantics { heading() },
        )
    }
    others.chunked(3).forEachIndexed { index, row ->
        item(key = "more-$index") {
            Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                row.forEach { other ->
                    PostTile(other, onClick = { onPost(other.id) }, modifier = Modifier.weight(1f).aspectRatio(1f))
                }
                repeat(3 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}
