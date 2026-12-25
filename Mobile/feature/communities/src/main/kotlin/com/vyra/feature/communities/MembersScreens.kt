package com.vyra.feature.communities

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.Community
import com.vyra.core.data.CommunityMember
import com.vyra.core.data.CommunityRole
import com.vyra.core.data.ModAction
import com.vyra.core.data.ModLogEntry
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.BackButton
import com.vyra.core.ui.PersonRow
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import com.vyra.core.ui.timeAgo

/** Who is in a community. Those who run it change roles and remove people from the menu next to each name. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunityMembersScreen(
    onBack: () -> Unit,
    onUser: (String) -> Unit,
    viewModel: CommunityMembersViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val members = viewModel.members.collectAsLazyPagingItems()
    val snackbar = remember { SnackbarHostState() }
    val handOver = viewModel.handOver
    var menuFor by remember { mutableStateOf<CommunityMember?>(null) }
    var removing by remember { mutableStateOf<CommunityMember?>(null) }
    var banning by remember { mutableStateOf<CommunityMember?>(null) }
    var newOwner by remember { mutableStateOf<CommunityMember?>(null) }
    ErrorSnackbar(state.error, snackbar, viewModel::dismissError)
    LaunchedEffect(state.handedOver) { if (state.handedOver && handOver) onBack() }
    val community = state.community
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(if (handOver) R.string.community_choose_owner else R.string.community_members),
                        fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TextField(
                value = state.query,
                onValueChange = viewModel::onQuery,
                placeholder = { Text(stringResource(R.string.community_search_members)) },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.onQuery("") }) { Icon(Icons.Filled.Close, stringResource(R.string.clear_search)) }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth().padding(16.dp, 8.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
                FilterChip(!state.team, onClick = { viewModel.onTeam(false) }, label = { Text(stringResource(R.string.community_everyone)) })
                FilterChip(state.team, onClick = { viewModel.onTeam(true) }, label = { Text(stringResource(R.string.community_team)) })
            }
            LazyColumn(Modifier.fillMaxSize()) {
                pagingStatus(members) { Nothing(R.string.community_no_members_found) }
                items(members.itemCount, key = members.itemKey { it.user.id }) { index ->
                    members[index]?.let { listed ->
                        val username = listed.user.username
                        val member = listed.copy(role = state.roles[username] ?: listed.role)
                        // Nobody hands a community to its owner.
                        if (username !in state.gone && !(handOver && member.role == CommunityRole.OWNER)) {
                            PersonRow(member.user, onClick = { if (handOver) newOwner = member else onUser(username) }) {
                                if (member.role != CommunityRole.MEMBER) {
                                    Text(
                                        stringResource(member.role.label),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                                if (!handOver && community?.canManage(member) == true) {
                                    IconButton(onClick = { menuFor = member }, enabled = username !in state.busy) {
                                        Icon(Icons.Filled.MoreVert, stringResource(R.string.community_manage_person, username))
                                    }
                                }
                            }
                        }
                    }
                }
                pagingFooter(members)
            }
        }
    }
    menuFor?.let { member ->
        MemberSheet(
            member = member,
            community = community ?: return@let,
            onDismiss = { menuFor = null },
            onRole = { viewModel.setRole(member, it) },
            onOwner = { newOwner = member },
            onRemove = { removing = member },
            onBan = { banning = member },
        )
    }
    removing?.let { member ->
        ReasonDialog(
            title = stringResource(R.string.community_remove_member_question, member.user.username),
            body = stringResource(R.string.community_remove_member_body),
            onConfirm = { removing = null; viewModel.remove(member, ban = false, reason = it) },
            onDismiss = { removing = null },
        )
    }
    banning?.let { member ->
        ReasonDialog(
            title = stringResource(R.string.community_ban_question, member.user.username),
            body = stringResource(R.string.community_ban_body),
            confirm = stringResource(R.string.community_ban),
            onConfirm = { banning = null; viewModel.remove(member, ban = true, reason = it) },
            onDismiss = { banning = null },
        )
    }
    newOwner?.let { member ->
        AlertDialog(
            onDismissRequest = { newOwner = null },
            title = { Text(stringResource(R.string.community_new_owner_question, member.user.username)) },
            text = { Text(stringResource(R.string.community_new_owner_body)) },
            confirmButton = {
                TextButton(onClick = { newOwner = null; viewModel.transfer(member) }) {
                    Text(stringResource(R.string.community_hand_over_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { newOwner = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemberSheet(
    member: CommunityMember,
    community: Community,
    onDismiss: () -> Unit,
    onRole: (CommunityRole) -> Unit,
    onOwner: () -> Unit,
    onRemove: () -> Unit,
    onBan: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            Text(
                "@${member.user.username}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
            )
            // The highest role first.
            community.rolesFor(member).reversed().forEach { role ->
                val label = when (role) {
                    CommunityRole.ADMIN -> R.string.community_make_admin
                    CommunityRole.MODERATOR -> R.string.community_make_moderator
                    else -> R.string.community_make_member
                }
                Choice(if (role == CommunityRole.MEMBER) Icons.Outlined.Person else Icons.Outlined.Shield, label) { onDismiss(); onRole(role) }
            }
            if (community.isOwner) Choice(Icons.Outlined.SwapHoriz, R.string.community_make_owner) { onDismiss(); onOwner() }
            val red = MaterialTheme.colorScheme.error
            Choice(Icons.Outlined.PersonRemove, R.string.community_remove_member, red) { onDismiss(); onRemove() }
            Choice(Icons.Outlined.Block, R.string.community_ban, red) { onDismiss(); onBan() }
        }
    }
}

@Composable
private fun Choice(icon: ImageVector, @StringRes label: Int, color: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = color)
        Text(stringResource(label), color = color)
    }
}

@Composable
private fun Nothing(@StringRes text: Int) {
    Text(
        stringResource(text),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(24.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BannedMembersScreen(onBack: () -> Unit, onUser: (String) -> Unit, viewModel: BannedMembersViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val banned = viewModel.banned.collectAsLazyPagingItems()
    val snackbar = remember { SnackbarHostState() }
    ErrorSnackbar(state.error, snackbar, viewModel::dismissError)
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.community_banned), fontWeight = FontWeight.Bold) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            pagingStatus(banned) { Nothing(R.string.community_no_banned) }
            items(banned.itemCount, key = banned.itemKey { it.user.id }) { index ->
                banned[index]?.let { person ->
                    val username = person.user.username
                    Column {
                        PersonRow(person.user, onClick = { onUser(username) }) {
                            if (username in state.lifted) {
                                Text(stringResource(R.string.community_ban_lifted), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                SmallButton(stringResource(R.string.community_unban), primary = false) { viewModel.unban(username) }
                            }
                        }
                        // Lined up with the name, past the photo.
                        if (person.reason.isNotBlank()) Reason(person.reason, Modifier.padding(start = 76.dp, end = 16.dp, bottom = 10.dp))
                    }
                }
            }
            pagingFooter(banned)
        }
    }
}

/** What moderators removed, with the reason, to put back what shouldn't have gone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemovedPostsScreen(onBack: () -> Unit, onUser: (String) -> Unit, viewModel: RemovedPostsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val posts = viewModel.posts.collectAsLazyPagingItems()
    val snackbar = remember { SnackbarHostState() }
    ErrorSnackbar(state.error, snackbar, viewModel::dismissError)
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.community_removed_posts), fontWeight = FontWeight.Bold) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            pagingStatus(posts) { Nothing(R.string.community_no_removed_posts) }
            items(posts.itemCount, key = posts.itemKey { it.id }) { index ->
                posts[index]?.let { post ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(16.dp, 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Author(post.author, post.createdAt, post.isEdited, onUser, Modifier.weight(1f))
                            if (post.id in state.restored) {
                                Text(stringResource(R.string.community_restored), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                SmallButton(stringResource(R.string.community_restore), primary = false) { viewModel.restore(post.id) }
                            }
                        }
                        Text(post.body)
                        post.link?.let { LinkRow(it) }
                        if (post.removalReason.isNotBlank()) Reason(post.removalReason)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            pagingFooter(posts)
        }
    }
}

@Composable
private fun Reason(reason: String, modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.community_reason, reason),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
        modifier = modifier,
    )
}

/** Every moderation action, newest first, so those who run a community can see what the others did. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunityLogScreen(onBack: () -> Unit, onUser: (String) -> Unit, viewModel: CommunityLogViewModel = hiltViewModel()) {
    val entries = viewModel.entries.collectAsLazyPagingItems()
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.community_log), fontWeight = FontWeight.Bold) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            pagingStatus(entries) { Nothing(R.string.community_log_empty) }
            items(entries.itemCount, key = entries.itemKey { it.id }) { index -> entries[index]?.let { LogRow(it, onUser) } }
            pagingFooter(entries)
        }
    }
}

@Composable
private fun LogRow(entry: ModLogEntry, onUser: (String) -> Unit) {
    // The person it was about, or else whoever did it.
    val person = entry.target ?: entry.actor
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (person != null) Modifier.clickable { onUser(person.username) } else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Avatar(entry.actor?.avatarUrl, entry.actor?.name.orEmpty(), 40.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
            Text(entry.sentence(), style = MaterialTheme.typography.bodyMedium)
            if (entry.reason.isNotBlank()) Reason(entry.reason)
            Text(
                timeAgo(entry.createdAt),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ModLogEntry.sentence(): String {
    val gone = stringResource(R.string.community_deleted_account)
    val by = actor?.username ?: gone
    val whom = target?.username ?: gone
    return when (action) {
        ModAction.APPROVED -> stringResource(R.string.community_log_approved, by, whom)
        ModAction.DECLINED -> stringResource(R.string.community_log_declined, by, whom)
        ModAction.REMOVED -> stringResource(R.string.community_log_removed, by, whom)
        ModAction.BANNED -> stringResource(R.string.community_log_banned, by, whom)
        ModAction.UNBANNED -> stringResource(R.string.community_log_unbanned, by, whom)
        ModAction.ROLE -> stringResource(R.string.community_log_role, by, whom, stringResource((newRole ?: CommunityRole.MEMBER).label))
        ModAction.NEW_OWNER -> stringResource(R.string.community_log_owner, by, whom)
        ModAction.POST_REMOVED -> stringResource(R.string.community_log_post_removed, by, whom)
        ModAction.POST_RESTORED -> stringResource(R.string.community_log_post_restored, by, whom)
        ModAction.PINNED -> stringResource(R.string.community_log_pinned, by)
        ModAction.UNPINNED -> stringResource(R.string.community_log_unpinned, by)
        ModAction.COMMENT_REMOVED -> stringResource(R.string.community_log_comment_removed, by, whom)
        ModAction.SETTINGS -> {
            val names = fields.mapNotNull { SETTING_NAMES[it] }.map { stringResource(it) }
            if (names.isEmpty()) stringResource(R.string.community_log_other, by) else stringResource(R.string.community_log_settings, by, names.joinToString(", "))
        }
        null -> stringResource(R.string.community_log_other, by)
    }
}

private val SETTING_NAMES = mapOf(
    "name" to R.string.community_field_name,
    "description" to R.string.community_field_about,
    "rules" to R.string.community_field_rules,
    "topics" to R.string.community_field_topics,
    "visibility" to R.string.community_field_visibility,
)

@get:StringRes
internal val CommunityRole.label
    get() = when (this) {
        CommunityRole.OWNER -> R.string.community_role_owner
        CommunityRole.ADMIN -> R.string.community_role_admin
        CommunityRole.MODERATOR -> R.string.community_role_moderator
        CommunityRole.MEMBER -> R.string.community_role_member
    }
