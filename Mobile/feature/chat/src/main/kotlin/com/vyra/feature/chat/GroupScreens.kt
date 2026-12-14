package com.vyra.feature.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import com.vyra.core.data.ChatMember
import com.vyra.core.data.ChatRepository
import com.vyra.core.data.User
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.PersonRow
import com.vyra.core.ui.RetryRow

/** A group's name and people. Admins can rename it and add or remove people. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupInfoScreen(
    onBack: () -> Unit,
    onUser: (String) -> Unit,
    onAddPeople: (String) -> Unit,
    onLeft: () -> Unit,
    viewModel: GroupInfoViewModel = hiltViewModel(),
) {
    val thread by viewModel.thread.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val me by viewModel.me.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<User?>(null) }
    LaunchedEffect(state.left) { if (state.left) onLeft() }
    val message = state.error?.text()
    LaunchedEffect(state.error) {
        if (message != null) {
            snackbar.showSnackbar(message)
            viewModel.errorShown()
        }
    }
    val chat = thread.chat
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { TopAppBar(title = { Text(stringResource(R.string.group_info)) }, navigationIcon = { BackButton(onBack) }) },
    ) { padding ->
        if (chat == null) {
            Column(Modifier.fillMaxSize().padding(padding)) {
                state.loadError?.let { RetryRow(it, viewModel::retry) } ?: LoadingRow()
            }
            return@Scaffold
        }
        val people = chat.others.size + 1
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item(key = "name") {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) {
                    ChatAvatar(chat, 88.dp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            chat.name(),
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (chat.amAdmin) {
                            IconButton(onClick = { renaming = true }, enabled = !state.changing) {
                                Icon(Icons.Outlined.Edit, stringResource(R.string.rename_group))
                            }
                        }
                    }
                    Text(
                        pluralStringResource(R.plurals.group_people, people, people),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider()
            }
            if (chat.amAdmin && people < ChatRepository.MAX_GROUP) {
                item(key = "add") {
                    Action(Icons.Outlined.PersonAdd, stringResource(R.string.add_people)) { onAddPeople(chat.id) }
                }
            }
            me?.let { account ->
                item(key = "me") {
                    val user = User(account.id, account.username, account.displayName, account.avatarUrl, account.isVerified)
                    PersonRow(user, onClick = null) { if (chat.amAdmin) AdminLabel() }
                }
            }
            items(chat.others.sortedByDescending(ChatMember::isAdmin), key = { it.user.id }) { member ->
                PersonRow(member.user, onClick = { onUser(member.user.username) }) {
                    if (member.isAdmin) AdminLabel()
                    if (chat.amAdmin && !member.isAdmin) {
                        IconButton(onClick = { removing = member.user }, enabled = !state.changing) {
                            Icon(Icons.Outlined.PersonRemove, stringResource(R.string.remove_from_group, member.user.name))
                        }
                    }
                }
            }
            item(key = "leave") {
                HorizontalDivider()
                Action(
                    Icons.AutoMirrored.Outlined.ExitToApp,
                    stringResource(R.string.leave_group),
                    color = MaterialTheme.colorScheme.error,
                ) { if (!state.changing) leaving = true }
            }
        }
    }
    if (renaming && chat != null) {
        RenameDialog(chat.title, onDismiss = { renaming = false }) {
            renaming = false
            viewModel.rename(it)
        }
    }
    removing?.let { user ->
        Question(
            title = stringResource(R.string.remove_question, user.name),
            body = stringResource(R.string.remove_member_body),
            action = stringResource(R.string.remove),
            onConfirm = { viewModel.remove(user) },
            onDismiss = { removing = null },
        )
    }
    if (leaving) {
        Question(
            title = stringResource(R.string.leave_group_question),
            body = stringResource(R.string.leave_group_body),
            action = stringResource(R.string.leave),
            onConfirm = viewModel::leave,
            onDismiss = { leaving = false },
        )
    }
}

@Composable
private fun AdminLabel() {
    Text(
        stringResource(R.string.group_admin),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.padding(horizontal = 8.dp),
    )
}

@Composable
private fun Action(
    icon: ImageVector,
    text: String,
    color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 28.dp, vertical = 16.dp),
    ) {
        Icon(icon, contentDescription = null, tint = color)
        Text(text, color = color, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    // Starts with the cursor after the old name, ready to change it.
    var title by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(current, TextRange(current.length)))
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_group)) },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { if (it.text.length <= ChatRepository.MAX_TITLE) title = it },
                label = { Text(stringResource(R.string.group_name)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(title.text) }, enabled = title.text.isNotBlank()) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Question(title: String, body: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
            ) { Text(action, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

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
