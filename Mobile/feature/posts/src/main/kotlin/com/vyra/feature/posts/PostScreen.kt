package com.vyra.feature.posts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.text.KeyboardOptions
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.common.AppError
import com.vyra.core.data.Comment
import com.vyra.core.data.Post
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.PostCard
import com.vyra.core.ui.RetryRow
import com.vyra.core.ui.ShowErrors
import com.vyra.core.ui.UserText
import com.vyra.core.ui.appError
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import com.vyra.core.ui.timeAgo
import kotlinx.coroutines.flow.Flow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostScreen(
    onBack: () -> Unit,
    onUser: (String) -> Unit,
    onPost: (String) -> Unit,
    onReportPost: (Post) -> Unit,
    onSendPost: (Post) -> Unit,
    onReportComment: (Comment) -> Unit,
    viewModel: PostViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val composer by viewModel.composer.collectAsStateWithLifecycle()
    val myId by viewModel.myId.collectAsStateWithLifecycle()
    val report = { comment: Comment ->
        if (myId != null && comment.author.id != myId) ({ onReportComment(comment) }) else null
    }
    val threads by viewModel.threads.collectAsStateWithLifecycle()
    val comments = viewModel.commentList.collectAsLazyPagingItems()
    val snackbar = remember { SnackbarHostState() }
    val input = remember { FocusRequester() }
    ShowErrors(viewModel.actions, snackbar)
    LaunchedEffect(composer.replyTo) { if (composer.replyTo != null) input.requestFocus() }

    val post = state.post
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.post)) }, navigationIcon = { BackButton(onBack) })
        },
        bottomBar = { if (post?.commentsEnabled == true) Composer(composer, viewModel, input) },
    ) { padding ->
        val error = state.error
        when {
            post != null -> LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                item(key = "post") {
                    PostCard(
                        post = post,
                        actions = viewModel.actions,
                        onUser = onUser,
                        onComments = { if (post.commentsEnabled) input.requestFocus() },
                        onOpen = null,
                        onReport = onReportPost,
                        onSend = onSendPost,
                    )
                    post.original?.let { original ->
                        TextButton(onClick = { onPost(original.id) }, Modifier.padding(horizontal = 8.dp)) {
                            Text("@${original.author.username}")
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                pagingStatus(comments) {
                    Text(
                        stringResource(if (post.commentsEnabled) R.string.no_comments else R.string.comments_off),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
                items(comments.itemCount, key = comments.itemKey { it.id }) { index ->
                    comments[index]?.let { comment ->
                        Thread(comment, threads[comment.id], post.commentsEnabled, viewModel, onUser, report)
                    }
                }
                pagingFooter(comments)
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
}

@Composable
private fun Thread(
    comment: Comment,
    replies: Flow<PagingData<Comment>>?,
    canReply: Boolean,
    viewModel: PostViewModel,
    onUser: (String) -> Unit,
    report: (Comment) -> (() -> Unit)?,
) {
    CommentRow(
        comment = comment,
        onUser = onUser,
        onReply = if (canReply) ({ viewModel.replyTo(comment, comment.id) }) else null,
        onDelete = { viewModel.delete(comment, threadId = null) },
        onReport = report(comment),
    )
    if (comment.replyCount > 0) {
        TextButton(onClick = { viewModel.toggleThread(comment.id) }, Modifier.padding(start = 56.dp)) {
            Text(
                if (replies != null) {
                    stringResource(R.string.hide_replies)
                } else {
                    pluralStringResource(R.plurals.show_replies, comment.replyCount, comment.replyCount)
                },
            )
        }
    }
    if (replies != null) {
        val items = replies.collectAsLazyPagingItems()
        // Threads are short. A long one grows by a page each time its end is drawn.
        Column(Modifier.padding(start = 40.dp)) {
            for (index in 0 until items.itemCount) {
                items[index]?.let { reply ->
                    CommentRow(
                        comment = reply,
                        onUser = onUser,
                        onReply = if (canReply) ({ viewModel.replyTo(reply, comment.id) }) else null,
                        onDelete = { viewModel.delete(reply, threadId = comment.id) },
                        onReport = report(reply),
                    )
                }
            }
            if (items.loadState.refresh is LoadState.Loading || items.loadState.append is LoadState.Loading) LoadingRow()
            items.loadState.refresh.appError?.let { RetryRow(it, items::retry) }
        }
    }
}

@Composable
private fun CommentRow(
    comment: Comment,
    onUser: (String) -> Unit,
    onReply: (() -> Unit)?,
    onDelete: () -> Unit,
    onReport: (() -> Unit)?,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
    ) {
        Avatar(
            comment.author.avatarUrl,
            comment.author.name,
            36.dp,
            Modifier.clickable { onUser(comment.author.username) },
        )
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    comment.author.username,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.clickable { onUser(comment.author.username) },
                )
                Text(
                    timeAgo(comment.createdAt),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            UserText(comment.body, comment.mentions, onUser)
            Row {
                if (onReply != null) TextButton(onClick = onReply) { Text(stringResource(R.string.reply)) }
                if (comment.canDelete) TextButton(onClick = onDelete) { Text(stringResource(R.string.delete)) }
                if (onReport != null) TextButton(onClick = onReport) { Text(stringResource(R.string.report)) }
            }
        }
    }
}

@Composable
private fun Composer(state: ComposerState, viewModel: PostViewModel, focus: FocusRequester) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.navigationBarsPadding().imePadding().padding(8.dp)) {
            state.error?.let { ErrorMessage(it.text(), Modifier.padding(8.dp)) }
            state.replyTo?.let { target ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.reply_to, target.author.username),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                    )
                    IconButton(onClick = viewModel::cancelReply) {
                        Icon(Icons.Filled.Close, stringResource(R.string.cancel_reply))
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = state.text,
                    onValueChange = viewModel::onText,
                    placeholder = { Text(stringResource(R.string.add_comment)) },
                    maxLines = 4,
                    shape = MaterialTheme.shapes.large,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.weight(1f).focusRequester(focus),
                )
                IconButton(onClick = viewModel::send, enabled = state.canSend) {
                    Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.send))
                }
            }
        }
    }
}
