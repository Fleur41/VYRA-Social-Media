package com.vyra.feature.profile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.Connection
import com.vyra.core.data.FollowStatus
import com.vyra.core.data.PeopleList
import com.vyra.core.data.PeopleRepository
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.text
import com.vyra.core.ui.PersonRow
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data class PeopleRoute(val list: PeopleList, val username: String)

data class PeopleState(
    /** People who left the list here: a request answered, an account unblocked, unrestricted or unmuted, a follower removed. */
    val gone: Set<String> = emptySet(),
    /** People with a button waiting for the server. */
    val busy: Set<String> = emptySet(),
    /** Follows and unfollows made here, by username, over what the list said. */
    val following: Map<String, FollowStatus> = emptyMap(),
    /** For the tabs; `null` until the profile has loaded. */
    val followersCount: Int? = null,
    val followingCount: Int? = null,
    val error: AppError? = null,
)

/** Followers and following of someone, side by side as on Instagram; or your follow requests, or blocked, restricted or muted accounts. */
@HiltViewModel
class PeopleViewModel(
    val list: PeopleList,
    val username: String,
    private val people: PeopleRepository,
    accounts: AccountRepository,
) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, people: PeopleRepository, accounts: AccountRepository) :
        this(handle.toRoute<PeopleRoute>().list, handle.toRoute<PeopleRoute>().username, people, accounts)

    /** Followers and following share one screen, with a tab for each. */
    val tabbed = list == PeopleList.FOLLOWERS || list == PeopleList.FOLLOWING

    private val lists = mutableMapOf<PeopleList, Flow<PagingData<Connection>>>()

    /** Loaded once each, when its tab is first shown. */
    fun people(list: PeopleList): Flow<PagingData<Connection>> =
        lists.getOrPut(list) { people.connections(list, username).cachedIn(viewModelScope) }

    val me: StateFlow<String?> = accounts.account.map { it?.username }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _state = MutableStateFlow(PeopleState())
    val state: StateFlow<PeopleState> = _state.asStateFlow()

    init {
        if (tabbed) {
            viewModelScope.launch {
                (people.profile(username) as? Outcome.Success)?.data?.let { profile ->
                    _state.update { it.copy(followersCount = profile.followersCount, followingCount = profile.followingCount) }
                }
            }
        }
    }

    fun answer(username: String, accept: Boolean) = leave(username) { people.answerRequest(username, accept) }

    fun unblock(username: String) = leave(username) { people.unblock(username) }

    fun unmute(username: String) = leave(username) { people.setMuted(username, mute = false) }

    fun unrestrict(username: String) = leave(username) { people.setRestricted(username, restrict = false) }

    /** From your own followers. */
    fun removeFollower(username: String) = leave(username) {
        people.removeFollower(username).also { result ->
            if (result is Outcome.Success) {
                _state.update { it.copy(followersCount = it.followersCount?.minus(1)?.coerceAtLeast(0)) }
            }
        }
    }

    fun setFollowing(username: String, follow: Boolean) = request(username, { people.setFollowing(username, follow) }) { state, status ->
        state.copy(following = state.following + (username to status))
    }

    fun errorShown() = _state.update { it.copy(error = null) }

    private fun leave(username: String, action: suspend () -> Outcome<Unit>) =
        request(username, action) { state, _ -> state.copy(gone = state.gone + username) }

    private fun <T> request(username: String, action: suspend () -> Outcome<T>, done: (PeopleState, T) -> PeopleState) {
        if (username in _state.value.busy) return
        _state.update { it.copy(busy = it.busy + username, error = null) }
        viewModelScope.launch {
            val result = action()
            _state.update {
                val state = it.copy(busy = it.busy - username)
                when (result) {
                    is Outcome.Success -> done(state, result.data)
                    is Outcome.Failure -> state.copy(error = result.error)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleScreen(onBack: () -> Unit, onUser: (String) -> Unit, viewModel: PeopleViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val me by viewModel.me.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val errorText = state.error?.text()
    LaunchedEffect(errorText) {
        if (errorText != null) {
            snackbar.showSnackbar(errorText)
            viewModel.errorShown()
        }
    }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (viewModel.tabbed) viewModel.username else stringResource(viewModel.list.title),
                        fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        val rows: @Composable (PeopleList) -> Unit = { list ->
            People(viewModel.people(list).collectAsLazyPagingItems(), list, viewModel, state, me, onUser) { removing = it }
        }
        if (!viewModel.tabbed) {
            Box(Modifier.fillMaxSize().padding(padding)) { rows(viewModel.list) }
            return@Scaffold
        }
        val tabs = listOf(PeopleList.FOLLOWERS, PeopleList.FOLLOWING)
        val pager = rememberPagerState(initialPage = tabs.indexOf(viewModel.list)) { tabs.size }
        val scope = rememberCoroutineScope()
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = pager.currentPage) {
                tabs.forEachIndexed { index, list ->
                    Tab(
                        selected = pager.currentPage == index,
                        onClick = { scope.launch { pager.animateScrollToPage(index) } },
                        text = { Text(tabLabel(list, state), fontWeight = FontWeight.SemiBold) },
                    )
                }
            }
            HorizontalPager(pager, beyondViewportPageCount = 1) { page -> rows(tabs[page]) }
        }
    }
    removing?.let { username ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.remove_follower_question)) },
            text = { Text(stringResource(R.string.remove_follower_body, username)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        removing = null
                        viewModel.removeFollower(username)
                    },
                ) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** "12 followers", or just "Followers" until the count has loaded. */
@Composable
private fun tabLabel(list: PeopleList, state: PeopleState): String {
    val count = if (list == PeopleList.FOLLOWERS) state.followersCount else state.followingCount
    return when {
        count == null -> stringResource(list.title)
        list == PeopleList.FOLLOWERS -> pluralStringResource(R.plurals.followers_tab, count, count)
        else -> pluralStringResource(R.plurals.following_tab, count, count)
    }
}

@Composable
private fun People(
    users: LazyPagingItems<Connection>,
    list: PeopleList,
    viewModel: PeopleViewModel,
    state: PeopleState,
    me: String?,
    onUser: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    // Your own followers get Remove, as on Instagram; everyone else gets a Follow button.
    val ownFollowers = list == PeopleList.FOLLOWERS && viewModel.username == me
    LazyColumn(Modifier.fillMaxSize()) {
        pagingStatus(users) { Nobody() }
        if (users.itemCount > 0 && users.itemSnapshotList.items.all { it.user.username in state.gone }) {
            item(key = "all-gone") { Nobody() }
        }
        items(users.itemCount, key = users.itemKey { it.user.id }) { index ->
            val connection = users[index] ?: return@items
            val username = connection.user.username
            if (username in state.gone) return@items
            PersonRow(connection.user, onClick = { onUser(username) }) {
                val enabled = username !in state.busy
                when {
                    list == PeopleList.BLOCKED -> SmallButton(stringResource(R.string.unblock), primary = false, enabled) {
                        viewModel.unblock(username)
                    }
                    list == PeopleList.MUTED -> SmallButton(stringResource(R.string.unmute_person), primary = false, enabled) {
                        viewModel.unmute(username)
                    }
                    list == PeopleList.RESTRICTED -> SmallButton(stringResource(R.string.unrestrict), primary = false, enabled) {
                        viewModel.unrestrict(username)
                    }
                    list == PeopleList.REQUESTS -> {
                        SmallButton(stringResource(R.string.confirm_request), primary = true, enabled) { viewModel.answer(username, accept = true) }
                        Spacer(Modifier.width(8.dp))
                        SmallButton(stringResource(R.string.delete_request), primary = false, enabled) { viewModel.answer(username, accept = false) }
                    }
                    username == me -> Unit
                    ownFollowers -> SmallButton(stringResource(R.string.remove), primary = false, enabled) { onRemove(username) }
                    else -> {
                        val status = state.following[username] ?: connection.followStatus
                        if (status != null) FollowButton(status, enabled) { viewModel.setFollowing(username, it) }
                    }
                }
            }
        }
        pagingFooter(users)
    }
}

/** Blue Follow, or grey Following and Requested, which take it back. */
@Composable
private fun FollowButton(status: FollowStatus, enabled: Boolean, onFollow: (Boolean) -> Unit) {
    when (status) {
        FollowStatus.NONE -> SmallButton(stringResource(R.string.follow), primary = true, enabled) { onFollow(true) }
        FollowStatus.PENDING -> SmallButton(stringResource(R.string.requested), primary = false, enabled) { onFollow(false) }
        FollowStatus.FOLLOWING -> SmallButton(stringResource(R.string.following), primary = false, enabled) { onFollow(false) }
    }
}

@Composable
internal fun SmallButton(text: String, primary: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val padding = PaddingValues(horizontal = 16.dp)
    val modifier = Modifier.height(32.dp)
    val label: @Composable () -> Unit = {
        Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
    if (primary) {
        Button(onClick, modifier, enabled = enabled, shape = shape, contentPadding = padding) { label() }
    } else {
        FilledTonalButton(
            onClick,
            modifier,
            enabled = enabled,
            shape = shape,
            contentPadding = padding,
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        ) { label() }
    }
}

@Composable
private fun Nobody() {
    Text(
        stringResource(R.string.nobody),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(24.dp),
    )
}

internal val PeopleList.title
    get() = when (this) {
        PeopleList.FOLLOWERS -> R.string.followers
        PeopleList.FOLLOWING -> R.string.following
        PeopleList.REQUESTS -> R.string.follow_requests
        PeopleList.BLOCKED -> R.string.blocked_accounts
        PeopleList.RESTRICTED -> R.string.restricted_accounts
        PeopleList.MUTED -> R.string.muted_accounts
        PeopleList.CLOSE_FRIENDS -> R.string.audience_close_friends
        PeopleList.STORY_HIDDEN -> R.string.hide_story_from
    }
