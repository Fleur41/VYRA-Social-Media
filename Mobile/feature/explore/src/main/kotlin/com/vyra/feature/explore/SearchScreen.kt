package com.vyra.feature.explore

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Handshake
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.User
import com.vyra.core.ui.PersonRow
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import javax.inject.Inject

@HiltViewModel
class SearchViewModel @Inject constructor(people: PeopleRepository) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /** Searches once typing pauses. A newer search cancels the one before it. */
    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    val results: Flow<PagingData<User>> = _query
        .map { it.trim() }
        .debounce { if (it.isEmpty()) 0L else PAUSE_MS }
        .distinctUntilChanged()
        .flatMapLatest { if (it.isEmpty()) flowOf(PagingData.empty()) else people.search(it) }
        .cachedIn(viewModelScope)

    fun onQuery(value: String) {
        _query.value = value.take(MAX_QUERY)
    }

    private companion object {
        const val PAUSE_MS = 350L
        const val MAX_QUERY = 50
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onUser: (String) -> Unit,
    onCommunities: () -> Unit,
    onOpportunities: () -> Unit,
    onLives: () -> Unit,
    viewModel: SearchViewModel = hiltViewModel()) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val results = viewModel.results.collectAsLazyPagingItems()
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.search)) }) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding()) {
            item(key = "field") {
                OutlinedTextField(
                    value = query,
                    onValueChange = viewModel::onQuery,
                    placeholder = { Text(stringResource(R.string.search_people)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { viewModel.onQuery("") }) {
                                Icon(Icons.Filled.Close, stringResource(R.string.clear))
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    shape = CircleShape,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (query.isBlank()) {
                item(key = "hint") { Hint(stringResource(R.string.start_typing)) }
                item(key = "explore") {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.browse_communities)) },
                        supportingContent = { Text(stringResource(R.string.browse_communities_hint)) },
                        leadingContent = { Icon(Icons.Outlined.Groups, contentDescription = null) },
                        modifier = Modifier.clickable(onClick = onCommunities),
                    )
                }
                item(key = "lives") {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.browse_lives)) },
                        supportingContent = { Text(stringResource(R.string.browse_lives_hint)) },
                        leadingContent = { Icon(Icons.Outlined.Videocam, contentDescription = null) },
                        modifier = Modifier.clickable(onClick = onLives),
                    )
                }
                item(key = "opportunities") {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.browse_opportunities)) },
                        supportingContent = { Text(stringResource(R.string.browse_opportunities_hint)) },
                        leadingContent = { Icon(Icons.Outlined.Handshake, contentDescription = null) },
                        modifier = Modifier.clickable(onClick = onOpportunities),
                    )
                }
            } else {
                pagingStatus(results) { Hint(stringResource(R.string.no_results, query.trim())) }
                items(results.itemCount, key = results.itemKey { it.id }) { index ->
                    results[index]?.let { user -> PersonRow(user, onClick = { onUser(user.username) }) }
                }
                pagingFooter(results)
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
}
