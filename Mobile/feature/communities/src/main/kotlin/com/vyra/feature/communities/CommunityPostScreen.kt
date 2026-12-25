package com.vyra.feature.communities

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.CommunityComment
import com.vyra.core.data.CommunityPost
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.PersonRow
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import com.vyra.core.ui.timeAgo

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
                        fontWeight = FontWeight.Bold,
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
                        onEdit = viewModel.editor::start,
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
    EditPostSheet(viewModel.editor)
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
    // Instagram's comment: photo, then the username and time on one line with the words under them.
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 6.dp),
    ) {
        Avatar(comment.author.avatarUrl, comment.author.name, 34.dp, Modifier.clickable { onUser(comment.author.username) })
        Column(Modifier.weight(1f).padding(top = 2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    comment.author.username,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).clickable { onUser(comment.author.username) },
                )
                Text(
                    timeAgo(comment.createdAt),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            Text(comment.body, style = MaterialTheme.typography.bodyMedium)
        }
        Box {
            IconButton(onClick = { open = true }, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Filled.MoreVert,
                    stringResource(R.string.more_options),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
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
    Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            // The text button beside the box brings its own space on the right; the join button doesn't.
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 12.dp, end = if (community.isMember) 4.dp else 12.dp, top = 8.dp, bottom = 8.dp),
        ) {
            if (community.isMember) {
                // The rounded box with a bold word beside it, as under Instagram's posts.
                TextField(
                    value = state.comment,
                    onValueChange = viewModel::onComment,
                    placeholder = { Text(stringResource(R.string.write_comment)) },
                    maxLines = 4,
                    enabled = !state.sending,
                    shape = RoundedCornerShape(22.dp),
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent,
                    ),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = viewModel::send, enabled = state.canSend) {
                    Text(stringResource(R.string.send), fontWeight = FontWeight.Bold)
                }
            } else {
                Text(
                    stringResource(R.string.join_to_comment),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                FilledTonalButton(onClick = onJoin) { Text(stringResource(R.string.open_community), fontWeight = FontWeight.SemiBold) }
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
        topBar = { TopAppBar(title = { Text(stringResource(R.string.join_requests), fontWeight = FontWeight.Bold) }, navigationIcon = { BackButton(onBack) }) },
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
                            null -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SmallButton(stringResource(R.string.approve), primary = true) { viewModel.decide(username, approve = true) }
                                SmallButton(stringResource(R.string.decline), primary = false) { viewModel.decide(username, approve = false) }
                            }
                        }
                    }
                }
            }
            pagingFooter(requests)
        }
    }
}

/** Instagram's small request buttons: the brand colour to accept, grey to turn down. */
@Composable
internal fun SmallButton(text: String, primary: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val padding = PaddingValues(horizontal = 16.dp)
    val modifier = Modifier.height(32.dp)
    val label: @Composable () -> Unit = {
        Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
    if (primary) {
        Button(onClick, modifier, shape = shape, contentPadding = padding) { label() }
    } else {
        FilledTonalButton(
            onClick,
            modifier,
            shape = shape,
            contentPadding = padding,
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        ) { label() }
    }
}
