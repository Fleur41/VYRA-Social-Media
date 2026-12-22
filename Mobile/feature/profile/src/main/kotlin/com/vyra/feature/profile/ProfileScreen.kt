package com.vyra.feature.profile

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.ui.platform.LocalContext
import androidx.paging.PagingData
import com.vyra.core.data.ProfileGrid
import com.vyra.core.designsystem.VyraIcons
import kotlinx.coroutines.flow.Flow
import androidx.annotation.StringRes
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
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VerifiedBadge
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.RetryRow
import com.vyra.core.ui.appError
import com.vyra.core.ui.PostTile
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
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.share_profile)
    val shareText = state.profile?.user?.username?.let { stringResource(R.string.share_profile_text, it, profileLink(it)) }
    ProfileContent(
        state = state,
        grids = viewModel.grids,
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
            IconButton(onClick = onSettings) { Icon(VyraIcons.Menu, stringResource(R.string.settings)) }
        },
        button = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ProfileButton(stringResource(R.string.edit_profile), onEdit, Modifier.weight(1f))
                ProfileButton(
                    shareTitle,
                    onClick = { shareText?.let { context.shareText(it, shareTitle) } },
                    modifier = Modifier.weight(1f),
                )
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
        grids = viewModel.grids,
        onRefresh = viewModel::refresh,
        onPost = onPost,
        onPeople = onPeople,
        stories = stories,
        navigationIcon = { BackButton(onBack) },
        topActions = {
            // Not on your own profile, which search can also open.
            state.profile?.takeIf { it.followStatus != null }?.let { profile ->
                SafetyMenu(
                    profile,
                    state.changing,
                    onReport,
                    onCloseFriend = viewModel::setCloseFriend,
                    onHideStory = viewModel::setStoryHidden,
                    onMute = viewModel::setMuted,
                    onRestrict = viewModel::setRestricted,
                    onBlock = viewModel::setBlocked,
                )
            }
        },
        button = { profile ->
            if (profile.isBlocked) {
                ProfileButton(
                    stringResource(R.string.unblock),
                    onClick = { viewModel.setBlocked(false) },
                    enabled = !state.changing,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (profile.followStatus != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FollowButton(profile, state.changing, viewModel::setFollowing, Modifier.weight(1f))
                    ProfileButton(
                        stringResource(R.string.message_person),
                        onClick = { onMessage(profile.user.username) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileContent(
    state: ProfileState,
    grids: Map<ProfileGrid, Flow<PagingData<Post>>>,
    onRefresh: () -> Unit,
    onPost: (String) -> Unit,
    onPeople: (PeopleList, String) -> Unit,
    stories: ProfileStorySlots,
    navigationIcon: @Composable () -> Unit,
    topActions: @Composable RowScope.() -> Unit = {},
    button: @Composable (Profile) -> Unit,
) {
    val profile = state.profile
    var tab by rememberSaveable { mutableStateOf(ProfileGrid.POSTS) }
    // Only the tab on screen loads; the others start when first opened.
    val posts = grids.getValue(tab).collectAsLazyPagingItems()
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { profile?.let { TopTitle(it) } },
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
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                    Column(
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Offline, the cached profile stays on screen under the message.
                        state.error?.let { ErrorMessage(it.text()) }
                        when {
                            profile != null -> Header(profile, onPeople, stories, button)
                            state.error == null -> LoadingRow()
                        }
                    }
                }
                if (profile == null) return@LazyVerticalGrid
                if (profile.canViewContent && !profile.isBlocked) {
                    item(key = "tabs", span = { GridItemSpan(maxLineSpan) }) { GridTabs(tab) { tab = it } }
                }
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
                        { EmptyTab(tab, own = profile.followStatus == null) }
                    }
                    else -> null
                }
                if (message != null) item(key = "message", span = { GridItemSpan(maxLineSpan) }) { message() }
                if (profile.canViewContent) {
                    items(posts.itemCount, key = posts.itemKey { "${tab.name}:${it.id}" }) { index ->
                        posts[index]?.let { post ->
                            // On the Reels tab every tile is a tall reel, so no mark is needed.
                            val tall = tab == ProfileGrid.REELS
                            PostTile(
                                post = post,
                                onClick = { onPost(post.id) },
                                modifier = Modifier.aspectRatio(if (tall) 9f / 16f else 3f / 4f),
                                showViews = tall,
                                markReels = !tall,
                            )
                        }
                    }
                }
                posts.loadState.append.appError?.let { error ->
                    item(key = "more-error", span = { GridItemSpan(maxLineSpan) }) { RetryRow(error, posts::retry) }
                }
            }
        }
    }
}

/** The username in the top bar, as on the profile itself: lock for private accounts, badge for verified ones. */
@Composable
private fun TopTitle(profile: Profile) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (profile.isPrivate) {
            Icon(Icons.Outlined.Lock, stringResource(R.string.private_account), Modifier.size(16.dp))
        }
        Text(
            profile.user.username,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (profile.user.isVerified) VerifiedBadge()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GridTabs(selected: ProfileGrid, onSelect: (ProfileGrid) -> Unit) {
    SecondaryTabRow(
        selectedTabIndex = selected.ordinal,
        containerColor = Color.Transparent,
        indicator = {
            TabRowDefaults.SecondaryIndicator(
                Modifier.tabIndicatorOffset(selected.ordinal),
                height = 1.5.dp,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
    ) {
        ProfileGrid.entries.forEach { grid ->
            val (icon, label) = when (grid) {
                ProfileGrid.POSTS -> VyraIcons.Grid to R.string.posts
                ProfileGrid.REELS -> VyraIcons.Reels to R.string.reels
                ProfileGrid.TAGGED -> VyraIcons.Tagged to R.string.tagged
            }
            Tab(
                selected = grid == selected,
                onClick = { onSelect(grid) },
                selectedContentColor = MaterialTheme.colorScheme.onSurface,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                icon = { Icon(icon, stringResource(label)) },
            )
        }
    }
}

@Composable
private fun EmptyTab(tab: ProfileGrid, own: Boolean) {
    val (icon, title) = when (tab) {
        ProfileGrid.POSTS -> VyraIcons.Grid to R.string.no_posts_title
        ProfileGrid.REELS -> VyraIcons.Reels to R.string.no_reels
        ProfileGrid.TAGGED -> VyraIcons.Tagged to if (own) R.string.no_tagged_you else R.string.no_tagged
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 32.dp),
    ) {
        Box(
            Modifier.size(72.dp).border(1.5.dp, MaterialTheme.colorScheme.onSurface, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, Modifier.size(34.dp)) }
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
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
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        if (canSee) stories.avatar(user) else Avatar(user.avatarUrl, user.name, 88.dp)
        Row(Modifier.weight(1f)) {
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
    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
        Text(user.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        if (profile.bio.isNotBlank()) Text(profile.bio, style = MaterialTheme.typography.bodyMedium)
        if (profile.location.isNotBlank()) {
            Text(
                profile.location,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (profile.website.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clickable(role = Role.Button) { runCatching { uris.openUri(profile.website) } }
                    .heightIn(min = 32.dp),
            ) {
                Icon(Icons.Outlined.Link, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.secondary)
                Text(
                    profile.website.substringAfter("://").trimEnd('/'),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    button(profile)
    if (canSee) stories.highlights(user)
}

/** The flat, rounded buttons under a profile; [primary] for the one to press, like Follow. */
@Composable
private fun ProfileButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        colors = if (primary) {
            ButtonDefaults.buttonColors()
        } else {
            ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
            )
        },
        contentPadding = PaddingValues(horizontal = 12.dp),
        // Looks compact; the touch area is still 48dp tall.
        modifier = modifier.height(36.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

private fun profileLink(username: String) = "vyra://users/$username"

private fun Context.shareText(text: String, title: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(send, title))
}

/** What `:feature:stories` adds to a profile: the photo with its story ring, and the highlights. */
class ProfileStorySlots(
    val avatar: @Composable (User) -> Unit = { Avatar(it.avatarUrl, it.name, 88.dp) },
    val highlights: @Composable (User) -> Unit = {},
)

@Composable
private fun SafetyMenu(
    profile: Profile,
    changing: Boolean,
    onReport: (String) -> Unit,
    onCloseFriend: (Boolean) -> Unit,
    onHideStory: (Boolean) -> Unit,
    onMute: (Boolean) -> Unit,
    onRestrict: (Boolean) -> Unit,
    onBlock: (Boolean) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var befriending by rememberSaveable { mutableStateOf(false) }
    var hiding by rememberSaveable { mutableStateOf(false) }
    var muting by rememberSaveable { mutableStateOf(false) }
    var restricting by rememberSaveable { mutableStateOf(false) }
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
            // Blocking already does more than these.
            if (!profile.isBlocked) {
                DropdownMenuItem(
                    text = {
                        Text(stringResource(if (profile.isCloseFriend) R.string.close_friend_remove else R.string.close_friend_add))
                    },
                    enabled = !changing,
                    onClick = {
                        open = false
                        if (profile.isCloseFriend) onCloseFriend(false) else befriending = true
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(if (profile.isStoryHidden) R.string.story_unhide else R.string.story_hide)) },
                    enabled = !changing,
                    onClick = {
                        open = false
                        if (profile.isStoryHidden) onHideStory(false) else hiding = true
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(if (profile.isMuted) R.string.unmute_person else R.string.mute_person)) },
                    enabled = !changing,
                    onClick = {
                        open = false
                        if (profile.isMuted) onMute(false) else muting = true
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(if (profile.isRestricted) R.string.unrestrict else R.string.restrict)) },
                    enabled = !changing,
                    onClick = {
                        open = false
                        if (profile.isRestricted) onRestrict(false) else restricting = true
                    },
                )
            }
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
    if (befriending) {
        AlertDialog(
            onDismissRequest = { befriending = false },
            title = { Text(stringResource(R.string.close_friend_question, username)) },
            text = { Text(stringResource(R.string.close_friend_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        befriending = false
                        onCloseFriend(true)
                    },
                ) { Text(stringResource(R.string.add)) }
            },
            dismissButton = { TextButton(onClick = { befriending = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (hiding) {
        AlertDialog(
            onDismissRequest = { hiding = false },
            title = { Text(stringResource(R.string.story_hide_question, username)) },
            text = { Text(stringResource(R.string.story_hide_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        hiding = false
                        onHideStory(true)
                    },
                ) { Text(stringResource(R.string.hide)) }
            },
            dismissButton = { TextButton(onClick = { hiding = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (muting) {
        AlertDialog(
            onDismissRequest = { muting = false },
            title = { Text(stringResource(R.string.mute_question, username)) },
            text = { Text(stringResource(R.string.mute_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        muting = false
                        onMute(true)
                    },
                ) { Text(stringResource(R.string.mute_person)) }
            },
            dismissButton = { TextButton(onClick = { muting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (restricting) {
        AlertDialog(
            onDismissRequest = { restricting = false },
            title = { Text(stringResource(R.string.restrict_question, username)) },
            text = { Text(stringResource(R.string.restrict_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        restricting = false
                        onRestrict(true)
                    },
                ) { Text(stringResource(R.string.restrict)) }
            },
            dismissButton = { TextButton(onClick = { restricting = false }) { Text(stringResource(R.string.cancel)) } },
        )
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
private fun FollowButton(profile: Profile, changing: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier) {
    val status = profile.followStatus ?: return
    var confirming by rememberSaveable { mutableStateOf(false) }
    if (status == FollowStatus.NONE) {
        ProfileButton(
            stringResource(if (profile.followsYou) R.string.follow_back else R.string.follow),
            onClick = { onChange(true) },
            enabled = !changing,
            primary = true,
            modifier = modifier,
        )
    } else {
        ProfileButton(
            stringResource(if (profile.isFollowing) R.string.following else R.string.requested),
            onClick = { if (profile.isFollowing) confirming = true else onChange(false) },
            enabled = !changing,
            modifier = modifier,
        )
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
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) { },
    ) {
        Text(compactNumber(value), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        // With large text, "Followers" and "Following" shrink to fit rather than both read "Follow…".
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = MaterialTheme.typography.bodyMedium.fontSize),
        )
    }
}
