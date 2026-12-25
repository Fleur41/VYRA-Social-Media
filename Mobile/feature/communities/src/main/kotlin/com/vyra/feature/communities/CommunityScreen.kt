package com.vyra.feature.communities

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Comment
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.Community
import com.vyra.core.data.CommunityPost
import com.vyra.core.data.User
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.reason
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import com.vyra.core.ui.timeAgo
import java.time.Instant

/** What a post's menu can do; moderation only shows to moderators. */
internal class PostMenuActions(
    val onReport: (CommunityPost) -> Unit,
    val onDelete: (CommunityPost) -> Unit,
    val onRemove: (CommunityPost, String) -> Unit,
    val onPin: (CommunityPost, Boolean) -> Unit,
    val onEdit: (CommunityPost) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunityScreen(
    onBack: () -> Unit,
    onPost: (String) -> Unit,
    onUser: (String) -> Unit,
    onRequests: (String) -> Unit,
    onMembers: (String) -> Unit,
    onManage: (String) -> Unit,
    onLives: (Community) -> Unit,
    onReportPost: (CommunityPost) -> Unit,
    onReportCommunity: (Community) -> Unit,
    viewModel: CommunityViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val me by viewModel.me.collectAsStateWithLifecycle()
    val account by viewModel.account.collectAsStateWithLifecycle()
    val posts = viewModel.posts.collectAsLazyPagingItems()
    val snackbar = remember { SnackbarHostState() }
    var writing by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val errorText = state.error?.text()
    LaunchedEffect(errorText) {
        if (errorText != null) {
            snackbar.showSnackbar(errorText)
            viewModel.dismissError()
        }
    }
    val community = state.community
    // Back from a post, its comments and anything pinned may have changed. The screen is composed
    // again on the way back, so only saved state knows it was shown before.
    var shown by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (shown) {
            viewModel.load()
            posts.refresh()
        }
        shown = true
        onPauseOrDispose { }
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Text(community?.name.orEmpty(), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = { BackButton(onBack) },
                actions = { if (community != null) CommunityMenu(community, { leaving = true }, { onReportCommunity(community) }) },
            )
        },
    ) { padding ->
        when {
            community == null && state.loadError != null -> ScreenMessage(
                title = stringResource(R.string.community_failed),
                body = state.loadError!!.text(),
                onRetry = viewModel::load,
                modifier = Modifier.padding(padding),
            )
            community == null -> LoadingRow(Modifier.padding(padding))
            else -> PullToRefreshBox(
                isRefreshing = posts.loadState.refresh is LoadState.Loading && posts.itemCount > 0,
                onRefresh = {
                    viewModel.load()
                    posts.refresh()
                },
                modifier = Modifier.fillMaxSize().padding(padding),
            ) {
                val actions = PostMenuActions(onReportPost, viewModel::delete, viewModel::remove, viewModel::setPinned, viewModel.editor::start)
                LazyColumn(Modifier.fillMaxSize()) {
                    item(key = "header") { Header(community, state.busy, viewModel::join, { leaving = true }, onRequests, onMembers, onManage, onLives) }
                    if (community.isMember) {
                        item(key = "write") { WriteRow(account?.avatarUrl, account?.displayName ?: account?.username.orEmpty()) { writing = true } }
                    }
                    if (!community.canRead) {
                        item(key = "closed") {
                            Text(
                                stringResource(R.string.private_posts_hidden),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                            )
                        }
                    } else {
                        items(state.pinned, key = { "pinned-" + it.id }) { post ->
                            CommunityPostItem(post, community, me, actions, onUser, { onPost(post.id) })
                        }
                        pagingStatus(posts) {
                            Text(
                                stringResource(if (community.isMember) R.string.no_posts_member else R.string.no_posts),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                            )
                        }
                        val pinned = state.pinned.map { it.id }.toSet()
                        items(posts.itemCount, key = posts.itemKey { it.id }) { index ->
                            // Pinned posts already show at the top.
                            posts[index]?.takeIf { it.id !in pinned }?.let { post ->
                                CommunityPostItem(post, community, me, actions, onUser, { onPost(post.id) })
                            }
                        }
                        pagingFooter(posts)
                    }
                }
            }
        }
    }
    if (writing) {
        val form by viewModel.newPost.collectAsStateWithLifecycle()
        PostSheet(
            title = R.string.new_post,
            button = R.string.publish,
            form = form,
            canSend = form.canSend,
            onBody = viewModel::onBody,
            onLink = viewModel::onLink,
            onSend = { viewModel.publish(onDone = { writing = false }) },
            onDismiss = { writing = false },
        )
    }
    EditPostSheet(viewModel.editor)
    if (leaving && community != null) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text(stringResource(if (community.isPending) R.string.withdraw_request_question else R.string.leave_question, community.name)) },
            text = { if (community.isPrivate && community.isMember) Text(stringResource(R.string.leave_private_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        leaving = false
                        viewModel.leave()
                    },
                ) { Text(stringResource(if (community.isPending) R.string.withdraw_request else R.string.leave)) }
            },
            dismissButton = { TextButton(onClick = { leaving = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun CommunityMenu(community: Community, onLeave: () -> Unit, onReport: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options)) }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        if (community.isMember && community.canLeave) {
            DropdownMenuItem(text = { Text(stringResource(R.string.leave)) }, onClick = { open = false; onLeave() })
        }
        DropdownMenuItem(text = { Text(stringResource(R.string.report_this_community)) }, onClick = { open = false; onReport() })
    }
}

/** Laid out like an Instagram profile: picture and numbers, the about text, then the buttons. */
@Composable
private fun Header(
    community: Community,
    busy: Boolean,
    onJoin: () -> Unit,
    onLeave: () -> Unit,
    onRequests: (String) -> Unit,
    onMembers: (String) -> Unit,
    onManage: (String) -> Unit,
    onLives: (Community) -> Unit,
) {
    var rulesOpen by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            CommunityBadge(community.name, 80.dp)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                Text(
                    community.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    communityFacts(community),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                // Like tapping the followers on a profile. A private community only shows its members to each other.
                if (community.canRead) {
                    Text(
                        stringResource(R.string.community_see_members),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable(role = Role.Button) { onMembers(community.slug) }.padding(vertical = 6.dp),
                    )
                }
            }
        }
        if (community.description.isNotBlank()) Text(community.description, style = MaterialTheme.typography.bodyMedium)
        if (community.topics.isNotEmpty()) {
            Text(
                community.topics.joinToString("  ") { "#$it" },
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (community.rules.isNotBlank()) {
            Text(
                stringResource(if (rulesOpen) R.string.hide_rules else R.string.show_rules),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable { rulesOpen = !rulesOpen }.padding(vertical = 2.dp),
            )
            if (rulesOpen) Text(community.rules, style = MaterialTheme.typography.bodyMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            val buttonModifier = Modifier.weight(1f).height(36.dp)
            when {
                // An owner can't leave before handing it over, which is under Manage.
                community.isOwner -> Unit
                // Like Following on Instagram: grey, and tapping it asks about leaving.
                community.isMember -> GreyButton(
                    stringResource(R.string.joined),
                    enabled = !busy && community.canLeave,
                    onClick = onLeave,
                    modifier = buttonModifier,
                )
                community.isPending -> GreyButton(stringResource(R.string.requested), enabled = !busy, onClick = onLeave, modifier = buttonModifier)
                else -> Button(
                    onClick = onJoin,
                    enabled = !busy,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = buttonModifier,
                ) {
                    Text(
                        stringResource(if (community.isPrivate) R.string.ask_to_join else R.string.join),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (community.canModerate) {
                GreyButton(stringResource(R.string.community_manage), onClick = { onManage(community.slug) }, modifier = buttonModifier)
            }
        }
        // Its lives are for members.
        if (community.isMember) {
            GreyButton(stringResource(R.string.community_lives), onClick = { onLives(community) }, modifier = Modifier.fillMaxWidth().height(36.dp))
        }
        if (community.canModerate && community.isPrivate) {
            GreyButton(
                stringResource(R.string.join_requests),
                onClick = { onRequests(community.slug) },
                modifier = Modifier.fillMaxWidth().height(36.dp),
            )
        }
        if (community.isPending) {
            Text(stringResource(R.string.request_waiting), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun GreyButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 12.dp),
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = modifier,
    ) { Text(text, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

/** Members start a post from here, with their picture next to it, instead of a floating button over the posts. */
@Composable
private fun WriteRow(avatarUrl: String?, name: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Avatar(avatarUrl, name, 36.dp)
        Text(
            stringResource(R.string.write_something),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .weight(1f)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(20.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun CommunityPostItem(
    post: CommunityPost,
    community: Community?,
    me: String?,
    actions: PostMenuActions,
    onUser: (String) -> Unit,
    onOpen: (() -> Unit)?,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier)
            .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 8.dp),
    ) {
        if (post.isPinned) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Outlined.PushPin, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.secondary)
                Text(stringResource(R.string.pinned), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelMedium)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Author(post.author, post.createdAt, post.isEdited, onUser, Modifier.weight(1f))
            PostMenu(post, isOwn = post.author.username == me, canModerate = community?.canModerate == true, actions)
        }
        Text(post.body, modifier = Modifier.padding(end = 12.dp), maxLines = if (onOpen != null) 8 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
        post.link?.let { LinkRow(it) }
        // Read out as "3 comments", not "3".
        val comments = pluralStringResource(R.plurals.comment_count, post.commentCount, post.commentCount)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.clearAndSetSemantics { contentDescription = comments },
        ) {
            Icon(Icons.AutoMirrored.Outlined.Comment, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(post.commentCount.toString(), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun Author(user: User, time: Instant, edited: Boolean, onUser: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.clickable { onUser(user.username) },
    ) {
        Avatar(user.avatarUrl, user.name, 36.dp)
        Column {
            Text(user.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val time = timeAgo(time)
            Text(
                if (edited) "$time · ${stringResource(R.string.edited)}" else time,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
internal fun LinkRow(url: String) {
    val uris = LocalUriHandler.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(end = 12.dp).clickable { runCatching { uris.openUri(url) } },
    ) {
        Icon(Icons.Outlined.Link, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.secondary)
        Text(url, color = MaterialTheme.colorScheme.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun PostMenu(post: CommunityPost, isOwn: Boolean, canModerate: Boolean, actions: PostMenuActions) {
    var open by remember { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options)) }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        if (isOwn) {
            DropdownMenuItem(text = { Text(stringResource(R.string.community_edit_post)) }, onClick = { open = false; actions.onEdit(post) })
            DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = { open = false; deleting = true })
        } else {
            DropdownMenuItem(text = { Text(stringResource(R.string.report)) }, onClick = { open = false; actions.onReport(post) })
        }
        if (canModerate) {
            DropdownMenuItem(
                text = { Text(stringResource(if (post.isPinned) R.string.unpin else R.string.pin)) },
                onClick = { open = false; actions.onPin(post, !post.isPinned) },
            )
            if (!isOwn) {
                DropdownMenuItem(text = { Text(stringResource(R.string.remove_post)) }, onClick = { open = false; removing = true })
            }
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.delete_community_post_question)) },
            confirmButton = {
                TextButton(onClick = { deleting = false; actions.onDelete(post) }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (removing) {
        ReasonDialog(
            title = stringResource(R.string.remove_post_question),
            onConfirm = { reason -> removing = false; actions.onRemove(post, reason) },
            onDismiss = { removing = false },
        )
    }
}

/** Moderators say why something was removed; the reason goes in the community's mod log. */
@Composable
internal fun ReasonDialog(
    title: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    body: String = stringResource(R.string.remove_body),
    confirm: String = stringResource(R.string.remove),
) {
    var reason by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(body)
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it.take(200) },
                    label = { Text(stringResource(R.string.remove_reason)) },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(reason) }) { Text(confirm, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PostSheet(
    @StringRes title: Int,
    @StringRes button: Int,
    form: NewPostState,
    canSend: Boolean,
    onBody: (String) -> Unit,
    onLink: (String) -> Unit,
    onSend: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().imePadding().padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            OutlinedTextField(
                value = form.body,
                onValueChange = onBody,
                placeholder = { Text(stringResource(R.string.post_placeholder)) },
                minLines = 4,
                enabled = !form.sending,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = form.link,
                onValueChange = onLink,
                label = { Text(stringResource(R.string.link_optional)) },
                placeholder = { Text("https://") },
                singleLine = true,
                enabled = !form.sending,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            form.error?.let { ErrorMessage(it.reason()) }
            VyraButton(
                text = stringResource(button),
                onClick = onSend,
                enabled = canSend || form.sending,
                loading = form.sending,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Shows while [editor] has a post open. */
@Composable
internal fun EditPostSheet(editor: PostEditor) {
    val edit = editor.edit.collectAsStateWithLifecycle().value ?: return
    PostSheet(
        title = R.string.community_edit_post_title,
        button = R.string.community_save,
        form = edit.form,
        canSend = edit.canSave,
        onBody = editor::onBody,
        onLink = editor::onLink,
        onSend = editor::save,
        onDismiss = editor::close,
    )
}
