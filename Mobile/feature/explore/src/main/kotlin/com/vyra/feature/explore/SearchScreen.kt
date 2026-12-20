package com.vyra.feature.explore

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Handshake
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.ExploreFeed
import com.vyra.core.data.Hashtag
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.Post
import com.vyra.core.data.PostRepository
import com.vyra.core.data.RecentSearch
import com.vyra.core.data.SearchRepository
import com.vyra.core.data.SearchTop
import com.vyra.core.data.Topic
import com.vyra.core.data.User
import com.vyra.core.data.ViewSource
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.PersonRow
import com.vyra.core.ui.RetryRow
import com.vyra.core.ui.compactNumber
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The tabs over search results. */
enum class ResultTab { TOP, ACCOUNTS, TAGS, POSTS }

/** A few people and tags for "Top"; the posts under them load as a list of their own. */
data class TopState(val result: SearchTop? = null, val loading: Boolean = false, val error: AppError? = null)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val people: PeopleRepository,
    private val posts: PostRepository,
    private val search: SearchRepository,
) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /** What was typed, once typing pauses. A newer search cancels the one before it. */
    private val words: Flow<String> = _query
        .map { it.trim() }
        .debounce { if (it.isEmpty()) 0L else PAUSE_MS }
        .distinctUntilChanged()

    private val _feed = MutableStateFlow<ExploreFeed>(ExploreFeed.ForYou)
    val feed: StateFlow<ExploreFeed> = _feed.asStateFlow()

    private val _topics = MutableStateFlow(emptyList<Topic>())

    /** Staff-chosen topics after For You, Trending and Reels. Without them, those three still work. */
    val topics: StateFlow<List<Topic>> = _topics.asStateFlow()

    val grid: Flow<PagingData<Post>> = _feed.flatMapLatest { posts.explore(it) }.cachedIn(viewModelScope)

    private val _tab = MutableStateFlow(ResultTab.TOP)
    val tab: StateFlow<ResultTab> = _tab.asStateFlow()

    val accounts: Flow<PagingData<User>> = words
        .flatMapLatest { if (it.isEmpty()) flowOf(PagingData.empty()) else people.search(it) }
        .cachedIn(viewModelScope)

    val tags: Flow<PagingData<Hashtag>> = words
        .flatMapLatest { if (it.length < MIN_QUERY) flowOf(PagingData.empty()) else search.hashtags(it) }
        .cachedIn(viewModelScope)

    val postResults: Flow<PagingData<Post>> = words
        .flatMapLatest { if (it.length < MIN_QUERY) flowOf(PagingData.empty()) else posts.search(it) }
        .cachedIn(viewModelScope)

    private val retries = MutableStateFlow(0)

    val top: StateFlow<TopState> = combine(words, retries) { query, _ -> query }
        .flatMapLatest { query ->
            if (query.length < MIN_QUERY) {
                flowOf(TopState())
            } else {
                flow {
                    emit(TopState(loading = true))
                    emit(
                        when (val result = search.top(query)) {
                            is Outcome.Success -> TopState(result.data)
                            is Outcome.Failure -> TopState(error = result.error)
                        },
                    )
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TopState())

    val recent: StateFlow<List<RecentSearch>> = search.recent.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        viewModelScope.launch {
            (search.topics() as? Outcome.Success)?.let { _topics.value = it.data }
        }
    }

    fun onQuery(value: String) {
        _query.value = value.take(MAX_QUERY)
    }

    fun choose(feed: ExploreFeed) {
        _feed.value = feed
    }

    fun choose(tab: ResultTab) {
        _tab.value = tab
    }

    fun retryTop() {
        retries.value++
    }

    /** Kept for next time: someone opened, a tag, or words searched for. */
    fun remember(search: RecentSearch) {
        if (search is RecentSearch.Words && search.text.isBlank()) return
        viewModelScope.launch { this@SearchViewModel.search.remember(search) }
    }

    fun forget(search: RecentSearch) {
        viewModelScope.launch { this@SearchViewModel.search.forget(search) }
    }

    fun forgetAll() {
        viewModelScope.launch { search.forgetAll() }
    }

    internal companion object {
        const val PAUSE_MS = 350L
        const val MAX_QUERY = 50

        /** The server searches tags and posts from two letters. */
        const val MIN_QUERY = 2
    }
}

/**
 * Explore first: a mosaic of posts and reels under topic chips. Tapping the search box shows recent searches;
 * typing shows results under Top, Accounts, Tags and Posts.
 */
@Composable
fun SearchScreen(
    onUser: (String) -> Unit,
    onPost: (String, ViewSource) -> Unit,
    onTag: (String) -> Unit,
    onCommunities: () -> Unit,
    onOpportunities: () -> Unit,
    onLives: () -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    var searching by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val leave = {
        viewModel.onQuery("")
        searching = false
        focus.clearFocus()
    }
    BackHandler(enabled = searching) { leave() }
    val openUser = { user: User ->
        viewModel.remember(RecentSearch.Person(user))
        onUser(user.username)
    }
    val openTag = { name: String ->
        viewModel.remember(RecentSearch.Tag(name))
        onTag(name)
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            SearchBar(
                query = query,
                searching = searching,
                onQuery = viewModel::onQuery,
                onFocused = { searching = true },
                onSearch = { viewModel.remember(RecentSearch.Words(query.trim())) },
                onLeave = leave,
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding()) {
            when {
                !searching && query.isBlank() -> Explore(viewModel, { onPost(it, ViewSource.EXPLORE) }, onCommunities, onLives, onOpportunities)
                query.isBlank() -> Recent(viewModel, openUser, openTag)
                else -> Results(viewModel, query, openUser, openTag) { onPost(it, ViewSource.SEARCH) }
            }
        }
    }
}

@Composable
private fun SearchBar(
    query: String,
    searching: Boolean,
    onQuery: (String) -> Unit,
    onFocused: () -> Unit,
    onSearch: () -> Unit,
    onLeave: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val hint = stringResource(R.string.search_everything)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
    ) {
        if (searching) {
            IconButton(onClick = onLeave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.close_search)) }
        } else {
            Box(Modifier.size(12.dp))
        }
        BasicTextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { if (it.isFocused) onFocused() }
                .semantics { contentDescription = hint },
            decorationBox = { field ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .background(colors.surfaceContainerHigh, RoundedCornerShape(12.dp))
                        .padding(start = 12.dp),
                ) {
                    Icon(Icons.Outlined.Search, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) Text(hint, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                        field()
                    }
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Close, stringResource(R.string.clear)) }
                    }
                }
            },
        )
    }
}

@Composable
private fun Explore(
    viewModel: SearchViewModel,
    onPost: (String) -> Unit,
    onCommunities: () -> Unit,
    onLives: () -> Unit,
    onOpportunities: () -> Unit,
) {
    val feed by viewModel.feed.collectAsStateWithLifecycle()
    val topics by viewModel.topics.collectAsStateWithLifecycle()
    val grid = viewModel.grid.collectAsLazyPagingItems()
    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "chips") {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                modifier = Modifier.padding(bottom = 8.dp),
            ) {
                val choices = listOf(
                    ExploreFeed.ForYou to R.string.for_you,
                    ExploreFeed.Trending to R.string.trending,
                    ExploreFeed.Reels to R.string.reels,
                )
                items(choices, key = { it.first.toString() }) { (choice, label) ->
                    FilterChip(selected = feed == choice, onClick = { viewModel.choose(choice) }, label = { Text(stringResource(label)) })
                }
                items(topics, key = { "topic:" + it.slug }) { topic ->
                    val choice = ExploreFeed.Topic(topic.slug)
                    FilterChip(selected = feed == choice, onClick = { viewModel.choose(choice) }, label = { Text(topic.name) })
                }
                item(key = "communities") { Shortcut(Icons.Outlined.Groups, R.string.browse_communities, onCommunities) }
                item(key = "lives") { Shortcut(Icons.Outlined.Videocam, R.string.browse_lives, onLives) }
                item(key = "opportunities") { Shortcut(Icons.Outlined.Handshake, R.string.browse_opportunities, onOpportunities) }
            }
        }
        pagingStatus(grid) { Hint(stringResource(R.string.explore_empty)) }
        postGrid(grid, keyPrefix = "explore", onPost = onPost)
        pagingFooter(grid)
    }
}

/** VYRA's own places, at the end of the chips. */
@Composable
private fun Shortcut(icon: ImageVector, label: Int, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text(stringResource(label)) },
        leadingIcon = { Icon(icon, null, Modifier.size(AssistChipDefaults.IconSize)) },
    )
}

@Composable
private fun Recent(viewModel: SearchViewModel, onUser: (User) -> Unit, onTag: (String) -> Unit) {
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize()) {
        if (recent.isEmpty()) {
            item(key = "hint") { Hint(stringResource(R.string.search_hint)) }
            return@LazyColumn
        }
        item(key = "header") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 4.dp)) {
                Text(
                    stringResource(R.string.recent),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                TextButton(onClick = viewModel::forgetAll) { Text(stringResource(R.string.clear_all)) }
            }
        }
        items(recent, key = { it.key() }) { search ->
            val remove = @Composable {
                IconButton(onClick = { viewModel.forget(search) }) {
                    Icon(Icons.Filled.Close, stringResource(R.string.forget_search, search.label()))
                }
            }
            when (search) {
                is RecentSearch.Person -> PersonRow(search.user, onClick = { onUser(search.user) }) { remove() }
                is RecentSearch.Tag -> IconRow(Icons.Outlined.Tag, "#" + search.name, null, { onTag(search.name) }, remove)
                is RecentSearch.Words -> IconRow(Icons.Outlined.Search, search.text, null, { viewModel.onQuery(search.text) }, remove)
            }
        }
    }
}

private fun RecentSearch.key() = when (this) {
    is RecentSearch.Person -> "person:" + user.id
    is RecentSearch.Tag -> "tag:" + name.lowercase()
    is RecentSearch.Words -> "words:" + text.lowercase()
}

private fun RecentSearch.label() = when (this) {
    is RecentSearch.Person -> user.username
    is RecentSearch.Tag -> "#$name"
    is RecentSearch.Words -> text
}

/** A row for a tag or some words: a round icon where a person's photo would be. */
@Composable
private fun IconRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
        ) { Icon(icon, null, Modifier.size(22.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing()
    }
}

@Composable
private fun TagRow(tag: Hashtag, onTag: (String) -> Unit) {
    IconRow(
        Icons.Outlined.Tag,
        "#" + tag.name,
        pluralStringResource(R.plurals.tag_posts, tag.postCount, compactNumber(tag.postCount)),
        onClick = { onTag(tag.name) },
    )
}

@Composable
private fun Results(
    viewModel: SearchViewModel,
    query: String,
    onUser: (User) -> Unit,
    onTag: (String) -> Unit,
    onPost: (String) -> Unit,
) {
    val tab by viewModel.tab.collectAsStateWithLifecycle()
    val short = query.trim().length < SearchViewModel.MIN_QUERY
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab.ordinal) {
            ResultTab.entries.forEach { each ->
                Tab(
                    selected = tab == each,
                    onClick = { viewModel.choose(each) },
                    text = {
                        Text(
                            stringResource(
                                when (each) {
                                    ResultTab.TOP -> R.string.tab_top
                                    ResultTab.ACCOUNTS -> R.string.tab_accounts
                                    ResultTab.TAGS -> R.string.tab_tags
                                    ResultTab.POSTS -> R.string.tab_posts
                                },
                            ),
                        )
                    },
                )
            }
        }
        val none = @Composable { Hint(stringResource(R.string.no_results, query.trim())) }
        when {
            short && tab != ResultTab.ACCOUNTS -> Hint(stringResource(R.string.keep_typing))
            tab == ResultTab.TOP -> Top(viewModel, onUser, onTag, onPost, none)
            tab == ResultTab.ACCOUNTS -> {
                val accounts = viewModel.accounts.collectAsLazyPagingItems()
                LazyColumn(Modifier.fillMaxSize()) {
                    pagingStatus(accounts) { none() }
                    items(accounts.itemCount, key = accounts.itemKey { it.id }) { index ->
                        accounts[index]?.let { user -> PersonRow(user, onClick = { onUser(user) }) }
                    }
                    pagingFooter(accounts)
                }
            }
            tab == ResultTab.TAGS -> {
                val tags = viewModel.tags.collectAsLazyPagingItems()
                LazyColumn(Modifier.fillMaxSize()) {
                    pagingStatus(tags) { none() }
                    items(tags.itemCount, key = tags.itemKey { it.name }) { index -> tags[index]?.let { TagRow(it, onTag) } }
                    pagingFooter(tags)
                }
            }
            else -> {
                val results = viewModel.postResults.collectAsLazyPagingItems()
                LazyColumn(Modifier.fillMaxSize()) {
                    pagingStatus(results) { none() }
                    postGrid(results, keyPrefix = "posts", compact = true, onPost = onPost)
                    pagingFooter(results)
                }
            }
        }
    }
}

/** A few people and tags, then the posts that match. */
@Composable
private fun Top(
    viewModel: SearchViewModel,
    onUser: (User) -> Unit,
    onTag: (String) -> Unit,
    onPost: (String) -> Unit,
    none: @Composable () -> Unit,
) {
    val top by viewModel.top.collectAsStateWithLifecycle()
    val results = viewModel.postResults.collectAsLazyPagingItems()
    val found = top.result
    LazyColumn(Modifier.fillMaxSize()) {
        val error = top.error
        when {
            top.loading -> item(key = "top-loading") { LoadingRow() }
            error != null -> item(key = "top-error") { RetryRow(error, viewModel::retryTop) }
        }
        if (found != null) {
            items(found.people.take(TOP_PEOPLE), key = { "person:" + it.id }) { user -> PersonRow(user, onClick = { onUser(user) }) }
            items(found.hashtags.take(TOP_TAGS), key = { "tag:" + it.name }) { TagRow(it, onTag) }
            if (results.itemCount > 0) {
                item(key = "posts-heading") { Heading(stringResource(R.string.tab_posts)) }
            }
        }
        postGrid(results, keyPrefix = "top", compact = true, onPost = onPost)
        val empty = found != null && found.people.isEmpty() && found.hashtags.isEmpty() &&
            results.itemCount == 0 && results.loadState.append.endOfPaginationReached
        if (empty) item(key = "none") { none() }
        pagingFooter(results)
    }
}

private const val TOP_PEOPLE = 5
private const val TOP_TAGS = 3

@Composable
private fun Heading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp).semantics { heading() },
    )
}

@Composable
internal fun Hint(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
}
