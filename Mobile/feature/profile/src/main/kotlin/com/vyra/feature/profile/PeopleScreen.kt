package com.vyra.feature.profile

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.PeopleList
import com.vyra.core.data.PeopleRepository
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.text
import com.vyra.core.ui.PersonRow
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data class PeopleRoute(val list: PeopleList, val username: String)

data class PeopleState(
    /** People whose request was answered, or who were unblocked, here. They leave the list without loading it again. */
    val answered: Set<String> = emptySet(),
    val answering: Set<String> = emptySet(),
    val error: AppError? = null,
)

@HiltViewModel
class PeopleViewModel @Inject constructor(handle: SavedStateHandle, private val people: PeopleRepository) : ViewModel() {
    private val route = handle.toRoute<PeopleRoute>()
    val list = route.list
    val users = people.people(route.list, route.username).cachedIn(viewModelScope)

    private val _state = MutableStateFlow(PeopleState())
    val state: StateFlow<PeopleState> = _state.asStateFlow()

    fun answer(username: String, accept: Boolean) = settle(username) { people.answerRequest(username, accept) }

    fun unblock(username: String) = settle(username) { people.unblock(username) }

    private fun settle(username: String, request: suspend () -> Outcome<Unit>) {
        if (username in _state.value.answering) return
        _state.update { it.copy(answering = it.answering + username, error = null) }
        viewModelScope.launch {
            val result = request()
            _state.update {
                val state = it.copy(answering = it.answering - username)
                when (result) {
                    is Outcome.Success -> state.copy(answered = state.answered + username)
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
    val users = viewModel.users.collectAsLazyPagingItems()
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(viewModel.list.title)) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            state.error?.let { error -> item(key = "answer-error") { ErrorMessage(error.text(), Modifier.padding(16.dp)) } }
            pagingStatus(users) { Nobody() }
            if (users.itemCount > 0 && users.itemSnapshotList.items.all { it.username in state.answered }) {
                item(key = "all-answered") { Nobody() }
            }
            items(users.itemCount, key = users.itemKey { it.id }) { index ->
                val user = users[index]
                if (user != null && user.username !in state.answered) {
                    PersonRow(user, onClick = { onUser(user.username) }) {
                        val enabled = user.username !in state.answering
                        if (viewModel.list == PeopleList.BLOCKED) {
                            TextButton(onClick = { viewModel.unblock(user.username) }, enabled = enabled) {
                                Text(stringResource(R.string.unblock))
                            }
                        }
                        if (viewModel.list == PeopleList.REQUESTS) {
                            TextButton(onClick = { viewModel.answer(user.username, accept = false) }, enabled = enabled) {
                                Text(stringResource(R.string.decline))
                            }
                            Button(onClick = { viewModel.answer(user.username, accept = true) }, enabled = enabled) {
                                Text(stringResource(R.string.accept))
                            }
                        }
                    }
                }
            }
            pagingFooter(users)
        }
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

private val PeopleList.title
    get() = when (this) {
        PeopleList.FOLLOWERS -> R.string.followers
        PeopleList.FOLLOWING -> R.string.following
        PeopleList.REQUESTS -> R.string.follow_requests
        PeopleList.BLOCKED -> R.string.blocked_accounts
    }
