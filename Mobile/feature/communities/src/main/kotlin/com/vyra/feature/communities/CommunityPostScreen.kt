package com.vyra.feature.communities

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
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.CommunityComment
import com.vyra.core.data.CommunityPost
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.PersonRow
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunityPostScreen(
    onBack: () -> Unit,
    onCommunity: (String) -> Unit,
    onUser: (String) -> Unit,
    onReportPost: (CommunityPost) -> Unit,
    onReportComment: (CommunityComment) -> Unit,
    viewModel: CommunityPostViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val me by viewModel.me.collectAsStateWithLifecycle()
    val comments = viewModel.comments.collectAsLazyPagingItems()
    val snackbar = remember { SnackbarHostState() }
    val errorText = state.error?.text()
    LaunchedEffect(errorText) {
        if (errorText != null) {
            snackbar.showSnackbar(errorText)
            viewModel.dismissError()
        }
    }
    LaunchedEffect(state.gone) { if (state.gone) onBack() }
    val post = state.post
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        post?.communityName.orEmpty(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    if (post != null) {
                        TextButton(onClick = { onCommunity(post.communitySlug) }) { Text(stringResource(R.string.open_community)) }
                    }
                },
            )
        },
        bottomBar = { if (post != null) CommentBar(state, viewModel, onJoin = { onCommunity(post.communitySlug) }) },
    ) { padding ->
        when {
            post == null && state.loadError != null -> ScreenMessage(
                title = stringResource(R.string.post_failed),
                body = state.loadError!!.text(),
                onRetry = viewModel::load,
                modifier = Modifier.padding(padding),
            )
            post == null -> LoadingRow(Modifier.padding(padding))
            else -> LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                item(key = "post") {
                    val actions = PostMenuActions(
                        onReport = onReportPost,
                        onDelete = { viewModel.deletePost() },
                        onRemove = { _, reason -> viewModel.removePost(reason) },
                        onPin = { _, pinned -> viewModel.setPinned(pinned) },
                    )
                    CommunityPostItem(post, state.community, me, actions, onUser, onOpen = null)
                }
                pagingStatus(comments) {
                    Text(
                        stringResource(R.string.no_community_comments),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                    )
                }
                items(comments.itemCount, key = comments.itemKey { it.id }) { index ->
                    comments[index]?.let { comment ->
                        CommentItem(
                            comment = comment,
                            isOwn = comment.author.username == me,
                            canModerate = state.community?.canModerate == true,
                            onUser = onUser,
                            onDelete = { viewModel.delete(comment) },
                            onRemove = { reason -> viewModel.remove(comment, reason) },
                            onReport = { onReportComment(comment) },
                        )
                    }
                }
                pagingFooter(comments)
            }
        }
    }
}

@Composable
private fun CommentItem(
    comment: CommunityComment,
    isOwn: Boolean,
    canModerate: Boolean,
    onUser: (String) -> Unit,
    onDelete: () -> Unit,
    onRemove: (String) -> Unit,
    onReport: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Author(comment.author, comment.createdAt, edited = false, onUser, Modifier.weight(1f))
            IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options)) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                if (isOwn) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = { open = false; deleting = true })
                } else {
                    DropdownMenuItem(text = { Text(stringResource(R.string.report)) }, onClick = { open = false; onReport() })
                    if (canModerate) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.remove_comment)) }, onClick = { open = false; removing = true })
                    }
                }
            }
        }
        Text(comment.body, modifier = Modifier.padding(start = 46.dp, end = 12.dp))
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.delete_comment_question)) },
            confirmButton = {
                TextButton(onClick = { deleting = false; onDelete() }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (removing) {
        ReasonDialog(
            title = stringResource(R.string.remove_comment_question),
            onConfirm = { removing = false; onRemove(it) },
            onDismiss = { removing = false },
        )
    }
}

/** Members write a comment; others are asked to join first. */
@Composable
private fun CommentBar(state: CommunityPostState, viewModel: CommunityPostViewModel, onJoin: () -> Unit) {
    val community = state.community ?: return
    Surface(tonalElevation = 3.dp) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(12.dp),
        ) {
            if (community.isMember) {
                OutlinedTextField(
                    value = state.comment,
                    onValueChange = viewModel::onComment,
                    placeholder = { Text(stringResource(R.string.write_comment)) },
                    maxLines = 4,
                    enabled = !state.sending,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = viewModel::send, enabled = state.canSend) {
                    Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.send))
                }
            } else {
                Text(
                    stringResource(R.string.join_to_comment),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = onJoin) { Text(stringResource(R.string.open_community)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JoinRequestsScreen(onBack: () -> Unit, onUser: (String) -> Unit, viewModel: JoinRequestsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val requests = viewModel.requests.collectAsLazyPagingItems()
    val snackbar = remember { SnackbarHostState() }
    val errorText = state.error?.text()
    LaunchedEffect(errorText) {
        if (errorText != null) {
            snackbar.showSnackbar(errorText)
            viewModel.dismissError()
        }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { TopAppBar(title = { Text(stringResource(R.string.join_requests)) }, navigationIcon = { BackButton(onBack) }) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            pagingStatus(requests) {
                Text(
                    stringResource(R.string.no_join_requests),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )
            }
            items(requests.itemCount, key = requests.itemKey { it.user.id }) { index ->
                requests[index]?.let { request ->
                    val username = request.user.username
                    PersonRow(request.user, onClick = { onUser(username) }) {
                        when (state.decided[username]) {
                            true -> Text(stringResource(R.string.approved), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            false -> Text(stringResource(R.string.declined), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            null -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { viewModel.decide(username, approve = false) }) { Text(stringResource(R.string.decline)) }
                                OutlinedButton(onClick = { viewModel.decide(username, approve = true) }) { Text(stringResource(R.string.approve)) }
                            }
                        }
                    }
                }
            }
            pagingFooter(requests)
        }
    }
}
