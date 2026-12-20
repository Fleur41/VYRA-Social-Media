package com.vyra.feature.profile

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.CommentRepository
import com.vyra.core.data.MyComment
import com.vyra.core.data.PostRepository
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.RemoteImage
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.text
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import com.vyra.core.ui.shortTime
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data object ActivityRoute

/** [question] and [warning] are asked before [action]. */
enum class ActivityTab(
    @param:StringRes val title: Int,
    @param:StringRes val note: Int,
    @param:StringRes val empty: Int,
    @param:StringRes val emptyBody: Int,
    @param:StringRes val action: Int,
    @param:StringRes val question: Int = 0,
    @param:StringRes val warning: Int = 0,
) {
    LIKES(
        title = R.string.activity_likes,
        note = R.string.activity_likes_note,
        empty = R.string.activity_likes_none,
        emptyBody = R.string.activity_likes_none_body,
        action = R.string.activity_unlike,
        question = R.string.activity_unlike_question,
        warning = R.string.activity_unlike_body,
    ),
    COMMENTS(
        title = R.string.activity_comments,
        note = R.string.activity_comments_note,
        empty = R.string.activity_comments_none,
        emptyBody = R.string.activity_comments_none_body,
        action = R.string.activity_delete,
        question = R.string.activity_delete_question,
        warning = R.string.activity_delete_body,
    ),
    WATCHED(
        title = R.string.activity_watched,
        note = R.string.activity_watched_note,
        empty = R.string.activity_watched_none,
        emptyBody = R.string.activity_watched_none_body,
        action = R.string.activity_clear,
        question = R.string.activity_clear_question,
        warning = R.string.activity_clear_body,
    ),
    /** Easily done again, so it isn't asked about. */
    NOT_INTERESTED(
        title = R.string.activity_hidden,
        note = R.string.activity_hidden_note,
        empty = R.string.activity_hidden_none,
        emptyBody = R.string.activity_hidden_none_body,
        action = R.string.activity_show_again,
    ),
}

data class ActivityState(
    /** What's ticked on the open tab, by id; `null` while taps open things instead. */
    val selected: Set<String>? = null,
    /** A clean-up is waiting for the server. */
    val busy: Boolean = false,
    val error: AppError? = null,
)

/** What this person liked, wrote, watched and didn't want to see, and taking it back. */
@HiltViewModel
class ActivityViewModel @Inject constructor(
    private val posts: PostRepository,
    private val comments: CommentRepository,
) : ViewModel() {
    // Each loads once its tab is opened.
    val liked = posts.liked().cachedIn(viewModelScope)
    val watched = posts.watched().cachedIn(viewModelScope)
    val notInterested = posts.notInterested().cachedIn(viewModelScope)
    val written = comments.mine().cachedIn(viewModelScope)

    private val _state = MutableStateFlow(ActivityState())
    val state: StateFlow<ActivityState> = _state.asStateFlow()

    /** The ticked comments themselves: deleting one needs to know its post and thread. */
    private val ticked = mutableMapOf<String, MyComment>()

    fun startSelecting() = _state.update { it.copy(selected = it.selected ?: emptySet()) }

    fun stopSelecting() {
        if (_state.value.busy) return
        ticked.clear()
        _state.update { it.copy(selected = null) }
    }

    fun toggle(id: String) = _state.update {
        if (it.busy || it.selected == null) it else it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id)
    }

    fun toggle(comment: MyComment) {
        ticked[comment.id] = comment
        toggle(comment.id)
    }

    /** Unlikes, deletes or shows again what's ticked on [tab], or empties the Watched list. */
    fun cleanUp(tab: ActivityTab) {
        val ids = _state.value.selected.orEmpty()
        if (_state.value.busy || (ids.isEmpty() && tab != ActivityTab.WATCHED)) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val result = when (tab) {
                ActivityTab.LIKES -> posts.unlikeAll(ids.toList())
                ActivityTab.COMMENTS -> comments.deleteMine(ids.mapNotNull(ticked::get))
                ActivityTab.WATCHED -> posts.clearWatched()
                ActivityTab.NOT_INTERESTED -> posts.showAgain(ids.toList())
            }
            when (result) {
                is Outcome.Success -> {
                    ticked.clear()
                    _state.value = ActivityState()
                }
                // What's ticked stays, to try again.
                is Outcome.Failure -> _state.update { it.copy(busy = false, error = result.error) }
            }
        }
    }

    fun errorShown() = _state.update { it.copy(error = null) }
}

/** Likes, comments, watched reels and posts marked Not interested, one tab each, as in Instagram's "Your activity". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen(
    onBack: () -> Unit,
    onPost: (String) -> Unit,
    onComment: (String) -> Unit,
    viewModel: ActivityViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val errorText = state.error?.text()
    LaunchedEffect(errorText) {
        if (errorText != null) {
            snackbar.showSnackbar(errorText)
            viewModel.errorShown()
        }
    }
    val pager = rememberPagerState { ActivityTab.entries.size }
    val scope = rememberCoroutineScope()
    var asking by rememberSaveable { mutableStateOf<ActivityTab?>(null) }
    BackHandler(enabled = state.selected != null, onBack = viewModel::stopSelecting)
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.activity_title), fontWeight = FontWeight.Bold) },
                navigationIcon = { BackButton(onBack) },
            )
        },
        bottomBar = {
            val tab = ActivityTab.entries[pager.currentPage]
            val count = state.selected?.size ?: 0
            if (count > 0) {
                Button(
                    onClick = { if (tab == ActivityTab.NOT_INTERESTED) viewModel.cleanUp(tab) else asking = tab },
                    enabled = !state.busy,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) { Text(stringResource(R.string.activity_with_count, stringResource(tab.action), count)) }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryScrollableTabRow(selectedTabIndex = pager.currentPage, edgePadding = 0.dp) {
                ActivityTab.entries.forEachIndexed { index, tab ->
                    Tab(
                        selected = pager.currentPage == index,
                        // What's ticked belongs to its own tab.
                        onClick = {
                            viewModel.stopSelecting()
                            scope.launch { pager.animateScrollToPage(index) }
                        },
                        enabled = !state.busy,
                        text = { Text(stringResource(tab.title), fontWeight = FontWeight.SemiBold, maxLines = 1) },
                    )
                }
            }
            HorizontalPager(pager, userScrollEnabled = state.selected == null) { page ->
                when (val tab = ActivityTab.entries[page]) {
                    ActivityTab.COMMENTS -> Comments(viewModel, state, onComment)
                    else -> Posts(tab, viewModel, state, onPost) { asking = tab }
                }
            }
        }
    }
    asking?.let { tab ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text(stringResource(tab.question)) },
            text = { Text(stringResource(tab.warning)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        asking = null
                        viewModel.cleanUp(tab)
                    },
                ) { Text(stringResource(tab.action), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { asking = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun Posts(tab: ActivityTab, viewModel: ActivityViewModel, state: ActivityState, onPost: (String) -> Unit, onClear: () -> Unit) {
    val list = when (tab) {
        ActivityTab.WATCHED -> viewModel.watched
        ActivityTab.NOT_INTERESTED -> viewModel.notInterested
        else -> viewModel.liked
    }
    PostGrid(
        list.collectAsLazyPagingItems(),
        tab.empty,
        tab.emptyBody,
        onClick = { if (state.selected == null) onPost(it.id) else viewModel.toggle(it.id) },
        selected = state.selected,
    ) {
        if (tab == ActivityTab.WATCHED) {
            Header(tab, stringResource(tab.action), enabled = !state.busy, onClear)
        } else {
            SelectHeader(tab, viewModel, state)
        }
    }
}

@Composable
private fun Comments(viewModel: ActivityViewModel, state: ActivityState, onComment: (String) -> Unit) {
    val comments = viewModel.written.collectAsLazyPagingItems()
    val tab = ActivityTab.COMMENTS
    LazyColumn(Modifier.fillMaxSize()) {
        pagingStatus(comments) { ScreenMessage(stringResource(tab.empty), stringResource(tab.emptyBody)) }
        if (comments.itemCount > 0) item(key = "header") { SelectHeader(tab, viewModel, state) }
        items(comments.itemCount, key = comments.itemKey { it.id }) { index ->
            val comment = comments[index] ?: return@items
            CommentRow(comment, state.selected?.contains(comment.id)) {
                if (state.selected == null) onComment(comment.postId) else viewModel.toggle(comment)
            }
        }
        pagingFooter(comments)
    }
}

@Composable
private fun SelectHeader(tab: ActivityTab, viewModel: ActivityViewModel, state: ActivityState) {
    val selecting = state.selected != null
    Header(
        tab,
        stringResource(if (selecting) R.string.cancel else R.string.activity_select),
        enabled = !state.busy,
        if (selecting) viewModel::stopSelecting else viewModel::startSelecting,
    )
}

/** What the list is, and the button for changing it. */
@Composable
private fun Header(tab: ActivityTab, button: String, enabled: Boolean, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        GridNote(stringResource(tab.note), Modifier.weight(1f))
        TextButton(onClick, enabled = enabled) { Text(button, fontWeight = FontWeight.SemiBold) }
    }
}

/** Whose post it's on, what was written and when, with the post's picture; [ticked] is null while not selecting. */
@Composable
private fun CommentRow(comment: MyComment, ticked: Boolean?, onClick: () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .semantics { if (ticked != null) selected = ticked }
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        if (ticked != null) Tick(ticked)
        Column(Modifier.weight(1f)) {
            Text(
                "${stringResource(R.string.activity_on_post, comment.postAuthor.username)} · ${shortTime(comment.createdAt)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(comment.body, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (comment.thumbnailUrl != null) {
            RemoteImage(comment.thumbnailUrl, contentDescription = null, modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)))
        }
    }
}
