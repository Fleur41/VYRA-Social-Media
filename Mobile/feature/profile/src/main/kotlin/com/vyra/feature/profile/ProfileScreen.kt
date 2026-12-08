package com.vyra.feature.profile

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    onPost: (String) -> Unit,
    onPeople: (PeopleList, String) -> Unit,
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
    )
}

@Composable
fun UserProfileScreen(
    onBack: () -> Unit,
    onPost: (String) -> Unit,
    onPeople: (PeopleList, String) -> Unit,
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
        navigationIcon = { BackButton(onBack) },
        followButton = { FollowButton(it, state.changingFollow, viewModel::setFollowing) },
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
    navigationIcon: @Composable () -> Unit,
    topActions: @Composable RowScope.() -> Unit = {},
    followButton: @Composable (Profile) -> Unit = {},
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
                            profile != null -> Header(profile, onPeople, followButton)
                            state.error == null -> LoadingRow()
                        }
                    }
                }
                if (profile == null) return@LazyVerticalGrid
                val refresh = posts.loadState.refresh
                val message: (@Composable () -> Unit)? = when {
                    !profile.canViewContent -> {
                        { PrivateNotice() }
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
private fun Header(profile: Profile, onPeople: (PeopleList, String) -> Unit, followButton: @Composable (Profile) -> Unit) {
    val uris = LocalUriHandler.current
    val user = profile.user
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Avatar(user.avatarUrl, user.name, 88.dp)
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
    followButton(profile)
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
private fun PrivateNotice() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(32.dp),
    ) {
        Icon(Icons.Outlined.Lock, contentDescription = null, Modifier.size(40.dp))
        Text(stringResource(R.string.private_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.private_body), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
