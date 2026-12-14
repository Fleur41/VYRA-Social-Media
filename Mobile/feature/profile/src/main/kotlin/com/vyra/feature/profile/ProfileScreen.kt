package com.vyra.feature.profile

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.FollowStatus
import com.vyra.core.data.PeopleList
import com.vyra.core.data.Post
import com.vyra.core.data.Profile
import com.vyra.core.data.User
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.RemoteImage
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VerifiedBadge
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.RetryRow
import com.vyra.core.ui.appError
import com.vyra.core.ui.compactNumber

@Composable
fun OwnProfileScreen(
    onSettings: () -> Unit,
    onEdit: () -> Unit,
    onPost: (String) -> Unit,
    onPeople: (PeopleList, String) -> Unit,
    stories: ProfileStorySlots = ProfileStorySlots(),
    viewModel: OwnProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.refresh() }
    ProfileContent(
        state = state,
        posts = viewModel.posts.collectAsLazyPagingItems(),
        onRefresh = viewModel::refresh,
        onPost = onPost,
        onPeople = onPeople,
        stories = stories,
        navigationIcon = {},
        topActions = {
            state.profile?.let { profile ->
                // Public accounts get no requests, but some may be left from when they were private.
                IconButton(onClick = { onPeople(PeopleList.REQUESTS, profile.user.username) }) {
                    Icon(Icons.Outlined.PersonAdd, stringResource(R.string.follow_requests))
                }
            }
            IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, stringResource(R.string.settings)) }
        },
        button = {
            FilledTonalButton(onClick = onEdit, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.edit_profile))
            }
        },
    )
}

@Composable
fun UserProfileScreen(
    onBack: () -> Unit,
    onPost: (String) -> Unit,
    onPeople: (PeopleList, String) -> Unit,
    onReport: (String) -> Unit,
    onMessage: (String) -> Unit,
    stories: ProfileStorySlots = ProfileStorySlots(),
    viewModel: UserProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.refresh() }
    ProfileContent(
        state = state,
        posts = viewModel.posts.collectAsLazyPagingItems(),
        onRefresh = viewModel::refresh,
        onPost = onPost,
        onPeople = onPeople,
        stories = stories,
        navigationIcon = { BackButton(onBack) },
        topActions = {
            // Not on your own profile, which search can also open.
            state.profile?.takeIf { it.followStatus != null }?.let { profile ->
                SafetyMenu(profile, state.changing, onReport, viewModel::setBlocked)
            }
        },
        button = { profile ->
            if (profile.isBlocked) {
                FilledTonalButton(
                    onClick = { viewModel.setBlocked(false) },
                    enabled = !state.changing,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.unblock)) }
            } else if (profile.followStatus != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { FollowButton(profile, state.changing, viewModel::setFollowing) }
                    FilledTonalButton(
                        onClick = { onMessage(profile.user.username) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.message_person)) }
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileContent(
    state: ProfileState,
    posts: LazyPagingItems<Post>,
    onRefresh: () -> Unit,
    onPost: (String) -> Unit,
    onPeople: (PeopleList, String) -> Unit,
    stories: ProfileStorySlots,
    navigationIcon: @Composable () -> Unit,
    topActions: @Composable RowScope.() -> Unit = {},
    button: @Composable (Profile) -> Unit,
) {
    val profile = state.profile
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        profile?.let { "@${it.user.username}" }.orEmpty(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = navigationIcon,
                actions = topActions,
            )
        },
    ) { padding ->
        if (state.notFound) {
            ScreenMessage(
                stringResource(R.string.not_found_title),
                stringResource(R.string.not_found_body),
                Modifier.padding(padding),
            )
            return@Scaffold
        }
        PullToRefreshBox(
            isRefreshing = state.refreshing && profile != null && posts.loadState.refresh !is LoadState.Loading,
            onRefresh = {
                onRefresh()
                posts.refresh()
            },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 110.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        // Offline, the cached profile stays on screen under the message.
                        state.error?.let { ErrorMessage(it.text()) }
                        when {
                            profile != null -> Header(profile, onPeople, stories, button)
                            state.error == null -> LoadingRow()
                        }
                    }
                }
                if (profile == null) return@LazyVerticalGrid
                val refresh = posts.loadState.refresh
                val message: (@Composable () -> Unit)? = when {
                    profile.isBlocked -> {
                        { Notice(Icons.Outlined.Block, R.string.blocked_title, R.string.blocked_body) }
                    }
                    !profile.canViewContent -> {
                        { Notice(Icons.Outlined.Lock, R.string.private_title, R.string.private_body) }
                    }
                    // The header already explains being offline.
                    refresh is LoadState.Error && state.error == null -> {
                        { RetryRow(refresh.appError!!, posts::retry) }
                    }
                    refresh is LoadState.Loading && posts.itemCount == 0 -> {
                        { LoadingRow() }
                    }
                    posts.itemCount == 0 && posts.loadState.append.endOfPaginationReached -> {
                        {
                            Text(
                                stringResource(R.string.no_posts),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(32.dp),
                            )
                        }
                    }
                    else -> null
                }
                if (message != null) item(key = "message", span = { GridItemSpan(maxLineSpan) }) { message() }
                if (profile.canViewContent) {
                    items(posts.itemCount, key = posts.itemKey { it.id }) { index ->
                        posts[index]?.let { post -> Tile(post) { onPost(post.id) } }
                    }
                }
                posts.loadState.append.appError?.let { error ->
                    item(key = "more-error", span = { GridItemSpan(maxLineSpan) }) { RetryRow(error, posts::retry) }
                }
            }
        }
    }
}

/** A post in the grid: its first photo, or its words. */
@Composable
private fun Tile(post: Post, onClick: () -> Unit) {
    val media = post.media.firstOrNull() ?: post.original?.media?.firstOrNull()
    val caption = post.caption.ifBlank { post.original?.caption.orEmpty() }
    Box(
        Modifier
            .aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        if (media?.imageUrl != null) {
            RemoteImage(media.imageUrl, media.altText.ifBlank { caption }.ifBlank { null }, Modifier.fillMaxSize())
            if (media.isVideo) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                )
            }
        } else {
            Text(
                caption,
                style = MaterialTheme.typography.bodySmall,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(10.dp),
            )
        }
    }
}

@Composable
private fun Header(
    profile: Profile,
    onPeople: (PeopleList, String) -> Unit,
    stories: ProfileStorySlots,
    button: @Composable (Profile) -> Unit,
) {
    val uris = LocalUriHandler.current
    val user = profile.user
    // Stories and highlights follow the same privacy as posts.
    val canSee = profile.canViewContent && !profile.isBlocked
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (canSee) stories.avatar(user) else Avatar(user.avatarUrl, user.name, 88.dp)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Count(profile.postsCount, stringResource(R.string.posts), Modifier.weight(1f))
            // Who follows a private account is private too.
            val open = { list: PeopleList -> if (profile.canViewContent) ({ onPeople(list, user.username) }) else null }
            Count(
                profile.followersCount,
                stringResource(R.string.followers),
                Modifier.weight(1f),
                open(PeopleList.FOLLOWERS),
            )
            Count(
                profile.followingCount,
                stringResource(R.string.following),
                Modifier.weight(1f),
                open(PeopleList.FOLLOWING),
            )
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(user.name, style = MaterialTheme.typography.titleLarge)
            if (user.isVerified) VerifiedBadge()
            if (profile.isPrivate) {
                Icon(Icons.Outlined.Lock, stringResource(R.string.private_account), Modifier.size(18.dp))
            }
        }
        if (profile.bio.isNotBlank()) Text(profile.bio)
        if (profile.location.isNotBlank()) {
            Text(profile.location, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (profile.website.isNotBlank()) {
            Text(
                profile.website.substringAfter("://").trimEnd('/'),
                color = MaterialTheme.colorScheme.secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clickable { runCatching { uris.openUri(profile.website) } }
                    .padding(vertical = 8.dp),
            )
        }
    }
    button(profile)
    if (canSee) stories.highlights(user)
}

/** What `:feature:stories` adds to a profile: the photo with its story ring, and the highlights. */
class ProfileStorySlots(
    val avatar: @Composable (User) -> Unit = { Avatar(it.avatarUrl, it.name, 88.dp) },
    val highlights: @Composable (User) -> Unit = {},
)

@Composable
private fun SafetyMenu(profile: Profile, changing: Boolean, onReport: (String) -> Unit, onBlock: (Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    val username = profile.user.username
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.report)) },
                onClick = {
                    open = false
                    onReport(username)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(if (profile.isBlocked) R.string.unblock else R.string.block)) },
                enabled = !changing,
                onClick = {
                    open = false
                    if (profile.isBlocked) onBlock(false) else confirming = true
                },
            )
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.block_question, username)) },
            text = { Text(stringResource(R.string.block_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        onBlock(true)
                    },
                ) { Text(stringResource(R.string.block), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun FollowButton(profile: Profile, changing: Boolean, onChange: (Boolean) -> Unit) {
    val status = profile.followStatus ?: return
    var confirming by rememberSaveable { mutableStateOf(false) }
    if (status == FollowStatus.NONE) {
        VyraButton(
            text = stringResource(if (profile.followsYou) R.string.follow_back else R.string.follow),
            onClick = { onChange(true) },
            loading = changing,
        )
    } else {
        FilledTonalButton(
            onClick = { if (profile.isFollowing) confirming = true else onChange(false) },
            enabled = !changing,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(stringResource(if (profile.isFollowing) R.string.following else R.string.requested))
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.unfollow_question, profile.user.username)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        onChange(false)
                    },
                ) { Text(stringResource(R.string.unfollow)) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun Notice(icon: ImageVector, @StringRes title: Int, @StringRes body: Int) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(32.dp),
    ) {
        Icon(icon, contentDescription = null, Modifier.size(40.dp))
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(body), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Count(value: Int, label: String, modifier: Modifier, onClick: (() -> Unit)? = null) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) { },
    ) {
        Text(compactNumber(value), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        // With large text, "Followers" and "Following" shrink to fit rather than both read "Follow…".
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = MaterialTheme.typography.bodySmall.fontSize),
        )
    }
}
