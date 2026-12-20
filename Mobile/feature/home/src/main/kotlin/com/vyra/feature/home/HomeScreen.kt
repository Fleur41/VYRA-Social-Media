package com.vyra.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.LoadState
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.Post
import com.vyra.core.data.PostRepository
import com.vyra.core.data.StoryRepository
import com.vyra.core.data.ViewSource
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.designsystem.VyraIcons
import com.vyra.core.ui.POST_CONTENT
import com.vyra.core.ui.PostActions
import com.vyra.core.ui.PostCard
import com.vyra.core.ui.ReportSeen
import com.vyra.core.ui.ShowErrors
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.vyra.core.designsystem.R as DesignR

@HiltViewModel
class HomeViewModel @Inject constructor(
    posts: PostRepository,
    people: PeopleRepository,
    private val stories: StoryRepository,
) : ViewModel() {
    val actions = PostActions(posts, viewModelScope)

    /** Following someone changes what belongs here, so the feed loads again after it. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val feed = people.followChanges.flatMapLatest { posts.home() }.cachedIn(viewModelScope)

    fun refreshStories() {
        viewModelScope.launch { stories.refreshPeople() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onCreate: () -> Unit,
    onPost: (String) -> Unit,
    onComments: (String) -> Unit,
    onUser: (String) -> Unit,
    onFindPeople: () -> Unit,
    onReport: (Post) -> Unit,
    onSend: (Post) -> Unit,
    onEdit: (Post) -> Unit,
    onInsights: (Post) -> Unit,
    storyTray: @Composable () -> Unit,
    bell: @Composable () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val feed = viewModel.feed.collectAsLazyPagingItems()
    val snackbar = remember { SnackbarHostState() }
    val list = rememberLazyListState()
    ShowErrors(viewModel.actions, snackbar)
    ReportSeen(list) { id ->
        // A reel only counts once it plays.
        feed.itemSnapshotList.items.find { it.id == id && !it.isReel }?.let { viewModel.actions.viewed(it, ViewSource.FEED) }
    }
    // A post you just shared appears first: show it if you were at the top.
    val firstId = if (feed.itemCount > 0) feed.peek(0)?.id else null
    LaunchedEffect(firstId) { if (list.firstVisibleItemIndex <= 1) list.scrollToItem(0) }

    // Like Instagram, the bar slides away while scrolling down the feed and back on the way up.
    val scrolling = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        modifier = Modifier.nestedScroll(scrolling.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Wordmark() },
                actions = {
                    IconButton(onClick = onCreate) { Icon(VyraIcons.Create, stringResource(R.string.create)) }
                    bell()
                },
                colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = MaterialTheme.colorScheme.surface),
                scrollBehavior = scrolling,
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = feed.loadState.refresh is LoadState.Loading && feed.itemCount > 0,
            onRefresh = {
                feed.refresh()
                viewModel.refreshStories()
            },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyColumn(Modifier.fillMaxSize(), list) {
                item(key = "stories") { storyTray() }
                pagingStatus(feed) { EmptyFeed(onFindPeople) }
                items(feed.itemCount, key = feed.itemKey { it.id }, contentType = { POST_CONTENT }) { index ->
                    feed[index]?.let { post ->
                        PostCard(
                            post = post,
                            actions = viewModel.actions,
                            onUser = onUser,
                            onComments = { onComments(post.id) },
                            onOpen = onPost,
                            onReport = onReport,
                            onSend = onSend,
                            onEdit = onEdit,
                            onInsights = onInsights,
                            onPlayed = { viewModel.actions.viewed(post, ViewSource.FEED) },
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                }
                pagingFooter(feed)
            }
        }
    }
}

/** The app's name in the brand's violet-to-blue, standing in for a logo. */
@Composable
private fun Wordmark() {
    val brand = stringResource(DesignR.string.app_brand)
    Text(
        brand,
        style = MaterialTheme.typography.headlineSmall.copy(
            brush = Brush.linearGradient(VyraColors.Spectrum),
            fontWeight = FontWeight.Black,
            letterSpacing = 1.5.sp,
        ),
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun EmptyFeed(onFindPeople: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 96.dp),
    ) {
        Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(R.string.empty_body),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        VyraButton(stringResource(R.string.find_people), onFindPeople)
    }
}
