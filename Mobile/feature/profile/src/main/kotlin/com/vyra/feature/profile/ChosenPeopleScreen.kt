package com.vyra.feature.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.PeopleList
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.User
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.PersonRow
import com.vyra.core.ui.RetryRow
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

/** [list] is [PeopleList.CLOSE_FRIENDS] or [PeopleList.STORY_HIDDEN]. */
@Serializable
data class ChosenPeopleRoute(val list: PeopleList)

data class ChosenPeopleState(
    /** In the list when it opened or added since; `null` until loaded. Someone removed stays, to undo it. */
    val shown: List<User>? = null,
    /** Ids of those in the list now. */
    val chosen: Set<String> = emptySet(),
    /** Ids of people with a button waiting for the server. */
    val busy: Set<String> = emptySet(),
    val loadError: AppError? = null,
    val error: AppError? = null,
)

/** Choosing your close friends, or who doesn't see your story: from your followers, or by searching. */
@HiltViewModel
class ChosenPeopleViewModel(
    val list: PeopleList,
    private val people: PeopleRepository,
    accounts: AccountRepository,
) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, people: PeopleRepository, accounts: AccountRepository) :
        this(handle.toRoute<ChosenPeopleRoute>().list, people, accounts)

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _state = MutableStateFlow(ChosenPeopleState())
    val state: StateFlow<ChosenPeopleState> = _state.asStateFlow()

    val myId: StateFlow<String?> = accounts.account.map { it?.id }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Your followers until something is typed: they're the ones who see your stories. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val results: Flow<PagingData<User>> =
        combine(_query.map { it.trim() }, accounts.account.filterNotNull().map { it.username }) { query, me -> query to me }
            .distinctUntilChanged()
            .flatMapLatest { (query, me) ->
                if (query.isEmpty()) {
                    people.people(PeopleList.FOLLOWERS, me)
                } else {
                    flow {
                        delay(TYPING_PAUSE)
                        emitAll(people.search(query))
                    }
                }
            }
            .cachedIn(viewModelScope)

    /** Each time the screen shows, because the profiles it opens can change the list too. */
    fun load() {
        _state.update { it.copy(loadError = null) }
        viewModelScope.launch {
            when (val result = people.everyone(list)) {
                is Outcome.Success -> _state.update { state ->
                    // Something tapped meanwhile is newer than this answer.
                    if (state.busy.isNotEmpty()) return@update state
                    val before = state.shown.orEmpty()
                    val new = result.data.filter { user -> before.none { it.id == user.id } }
                    state.copy(shown = new + before, chosen = result.data.mapTo(mutableSetOf()) { it.id })
                }
                is Outcome.Failure -> _state.update { it.copy(loadError = result.error) }
            }
        }
    }

    fun onQuery(value: String) {
        _query.value = value.take(MAX_QUERY)
    }

    /** Adds them, or takes them out if they're in the list. */
    fun toggle(user: User) {
        val before = _state.value
        if (before.shown == null || user.id in before.busy) return
        val add = user.id !in before.chosen
        _state.update { it.copy(busy = it.busy + user.id, error = null) }
        viewModelScope.launch {
            val result = if (list == PeopleList.CLOSE_FRIENDS) {
                people.setCloseFriend(user.username, add)
            } else {
                people.setStoryHidden(user.username, add)
            }
            _state.update { state ->
                val done = state.copy(busy = state.busy - user.id)
                when (result) {
                    is Outcome.Failure -> done.copy(error = result.error)
                    is Outcome.Success -> done.copy(
                        chosen = if (add) done.chosen + user.id else done.chosen - user.id,
                        shown = done.shown.orEmpty().let { shown -> if (shown.any { it.id == user.id }) shown else listOf(user) + shown },
                    )
                }
            }
        }
    }

    fun errorShown() = _state.update { it.copy(error = null) }

    private companion object {
        const val TYPING_PAUSE = 300L
        const val MAX_QUERY = 50
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChosenPeopleScreen(onBack: () -> Unit, onUser: (String) -> Unit, viewModel: ChosenPeopleViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val myId by viewModel.myId.collectAsStateWithLifecycle()
    val results = viewModel.results.collectAsLazyPagingItems()
    val snackbar = remember { SnackbarHostState() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.load() }
    val errorText = state.error?.text()
    LaunchedEffect(errorText) {
        if (errorText != null) {
            snackbar.showSnackbar(errorText)
            viewModel.errorShown()
        }
    }
    val closeFriends = viewModel.list == PeopleList.CLOSE_FRIENDS
    val row: @Composable (User) -> Unit = { user ->
        val chosen = user.id in state.chosen
        val action = when {
            closeFriends -> if (chosen) R.string.remove else R.string.add
            else -> if (chosen) R.string.story_unhide_short else R.string.hide
        }
        PersonRow(user, onClick = { onUser(user.username) }) {
            SmallButton(stringResource(action), primary = !chosen, enabled = user.id !in state.busy) { viewModel.toggle(user) }
        }
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(viewModel.list.title), fontWeight = FontWeight.Bold) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding()) {
            item(key = "search") { PeopleSearch(query, viewModel::onQuery) }
            // Without the list, nobody's button could say the right thing.
            val shown = state.shown
            if (shown == null) {
                item(key = "list") { state.loadError?.let { RetryRow(it, viewModel::load) } ?: LoadingRow() }
                return@LazyColumn
            }
            val searching = query.isNotBlank()
            val above = if (searching) emptySet() else shown.mapTo(mutableSetOf()) { it.id }
            if (!searching) {
                item(key = "note") { Grey(if (closeFriends) R.string.close_friends_note else R.string.story_hidden_note) }
                if (shown.isEmpty()) {
                    item(key = "none") { Grey(if (closeFriends) R.string.close_friends_empty else R.string.story_hidden_empty) }
                }
                items(shown, key = { "in-${it.id}" }) { row(it) }
                if (results.itemSnapshotList.items.any { it.id !in above }) {
                    item(key = "followers") {
                        Text(
                            stringResource(R.string.chosen_followers),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
                        )
                    }
                }
            }
            pagingStatus(results) { if (searching) Grey(R.string.no_people) }
            items(results.itemCount, key = results.itemKey { it.id }) { index ->
                results[index]?.takeIf { it.id != myId && it.id !in above }?.let { row(it) }
            }
            pagingFooter(results)
        }
    }
}

@Composable
private fun Grey(text: Int) {
    Text(
        stringResource(text),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** A filled, rounded search box, as in Chats. */
@Composable
private fun PeopleSearch(query: String, onQuery: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val hint = stringResource(R.string.search_people)
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).semantics { contentDescription = hint },
        decorationBox = { field ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .background(colors.surfaceContainerHigh, RoundedCornerShape(12.dp))
                    .padding(start = 12.dp),
            ) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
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
