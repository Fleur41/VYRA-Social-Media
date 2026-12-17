package com.vyra.feature.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import com.vyra.core.data.ChatRepository
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.text
import com.vyra.core.ui.PersonRow

/** Chooses people to add to a group. Those already in it aren't shown. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddPeopleScreen(onBack: () -> Unit, viewModel: AddPeopleViewModel = hiltViewModel()) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val thread by viewModel.thread.collectAsStateWithLifecycle()
    val myId by viewModel.myId.collectAsStateWithLifecycle()
    val people = viewModel.results.collectAsLazyPagingItems()
    LaunchedEffect(state.done) { if (state.done) onBack() }
    val members = thread.chat?.others.orEmpty().mapTo(mutableSetOf()) { it.user.id }
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.add_people)) }, navigationIcon = { BackButton(onBack) }) },
        bottomBar = {
            if (state.chosen.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.navigationBarsPadding().imePadding().padding(16.dp),
                    ) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(state.chosen, key = { it.id }) { user ->
                                InputChip(
                                    selected = true,
                                    onClick = { viewModel.toggle(user) },
                                    label = { Text(user.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    trailingIcon = {
                                        Icon(Icons.Filled.Close, stringResource(R.string.remove_person, user.name), Modifier.size(18.dp))
                                    },
                                )
                            }
                        }
                        state.error?.let { ErrorMessage(it.text()) }
                        VyraButton(
                            text = pluralStringResource(R.plurals.add_count, state.chosen.size, state.chosen.size),
                            onClick = viewModel::add,
                            loading = state.adding,
                        )
                    }
                }
            }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item(key = "search") { SearchField(query, viewModel::onQuery, stringResource(R.string.search_people)) }
            if (viewModel.room <= 0 && state.chosen.isNotEmpty()) {
                item(key = "full") { Hint(pluralStringResource(R.plurals.group_full, ChatRepository.MAX_GROUP, ChatRepository.MAX_GROUP)) }
            }
            peopleRows(people, query, myId, hidden = members) { user ->
                val chosen = state.chosen.any { it.id == user.id }
                PersonRow(
                    user,
                    onClick = { viewModel.toggle(user) },
                    modifier = Modifier.semantics {
                        role = Role.Checkbox
                        toggleableState = ToggleableState(chosen)
                    },
                ) { Checkbox(checked = chosen, onCheckedChange = null, Modifier.clearAndSetSemantics { }) }
            }
        }
    }
}
