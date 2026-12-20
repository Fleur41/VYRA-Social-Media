package com.vyra.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.data.Chat
import com.vyra.core.data.ChatMember
import com.vyra.core.data.ChatRepository
import com.vyra.core.data.ChatStatus
import com.vyra.core.data.User
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.PersonRow
import com.vyra.core.ui.RetryRow

private enum class Ask { RESTRICT, BLOCK, LEAVE }

/**
 * A chat's details, as Instagram shows them: the photo and name, round buttons for the profile, calls and muting,
 * the group's people, and at the bottom, in red, what ends the chat.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatDetailsScreen(
    onBack: () -> Unit,
    onUser: (String) -> Unit,
    onAddPeople: (String) -> Unit,
    onCall: (chatId: String, video: Boolean) -> Unit,
    onReportUser: (String) -> Unit,
    onClosed: () -> Unit,
    viewModel: ChatDetailsViewModel = hiltViewModel(),
) {
    val thread by viewModel.thread.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val me by viewModel.me.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf<Ask?>(null) }
    var removing by remember { mutableStateOf<User?>(null) }
    LaunchedEffect(state.closed) { if (state.closed) onClosed() }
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
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.details_title), fontWeight = FontWeight.Bold) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        if (chat == null) {
            Column(Modifier.fillMaxSize().padding(padding)) {
                state.loadError?.let { RetryRow(it, viewModel::retry) } ?: LoadingRow()
            }
            return@Scaffold
        }
        val person = chat.person
        val enabled = !state.changing
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item(key = "header") {
                Header(chat, canRename = chat.isGroup && chat.amAdmin, enabled = enabled) { renaming = true }
                Buttons(chat, enabled, onUser, onAddPeople, onCall, viewModel::setMuted)
                HorizontalDivider(Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
            if (chat.isGroup) {
                item(key = "people-title") {
                    val people = chat.others.size + 1
                    Text(
                        pluralStringResource(R.plurals.group_people, people, people),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
                    )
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
                            IconButton(onClick = { removing = member.user }, enabled = enabled) {
                                Icon(Icons.Outlined.PersonRemove, stringResource(R.string.remove_from_group, member.user.name))
                            }
                        }
                    }
                }
                item(key = "people-end") { HorizontalDivider(Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outlineVariant) }
            }
            item(key = "danger") {
                Column(Modifier.padding(vertical = 8.dp)) {
                    if (person != null) {
                        DangerRow(stringResource(R.string.report), enabled) { onReportUser(person.username) }
                        // Among requests it has already been moved, or never left them.
                        if (chat.status == ChatStatus.ACTIVE) {
                            DangerRow(stringResource(R.string.restrict), enabled) { asking = Ask.RESTRICT }
                        }
                        DangerRow(stringResource(R.string.block), enabled) { asking = Ask.BLOCK }
                    }
                    DangerRow(stringResource(if (chat.isGroup) R.string.leave_group else R.string.delete_chat), enabled) {
                        asking = Ask.LEAVE
                    }
                }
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
    val person = chat?.person
    when (asking) {
        Ask.RESTRICT -> if (person != null) {
            Question(
                title = stringResource(R.string.restrict_question, person.username),
                body = stringResource(R.string.restrict_body),
                action = stringResource(R.string.restrict),
                onConfirm = { viewModel.restrict(person) },
                onDismiss = { asking = null },
            )
        }
        Ask.BLOCK -> if (person != null) {
            Question(
                title = stringResource(R.string.block_question, person.username),
                body = stringResource(R.string.block_body),
                action = stringResource(R.string.block),
                onConfirm = { viewModel.block(person) },
                onDismiss = { asking = null },
            )
        }
        Ask.LEAVE -> if (chat != null) {
            Question(
                title = stringResource(if (chat.isGroup) R.string.leave_group_question else R.string.delete_chat_question),
                body = stringResource(if (chat.isGroup) R.string.leave_group_body else R.string.delete_chat_body),
                action = stringResource(if (chat.isGroup) R.string.leave else R.string.delete),
                onConfirm = viewModel::leave,
                onDismiss = { asking = null },
            )
        }
        null -> Unit
    }
}

@Composable
private fun Header(chat: Chat, canRename: Boolean, enabled: Boolean, onRename: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
    ) {
        ChatAvatar(chat, 88.dp)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Text(
                chat.name(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (canRename) {
                IconButton(onClick = onRename, enabled = enabled) {
                    Icon(Icons.Outlined.Edit, stringResource(R.string.rename_group))
                }
            }
        }
        chat.person?.let {
            Text("@${it.username}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Instagram's round buttons under the name. */
@Composable
private fun Buttons(
    chat: Chat,
    enabled: Boolean,
    onUser: (String) -> Unit,
    onAddPeople: (String) -> Unit,
    onCall: (chatId: String, video: Boolean) -> Unit,
    onMute: (Boolean) -> Unit,
) {
    val person = chat.person
    val active = chat.status == ChatStatus.ACTIVE
    // Nobody to call once the other person's account is gone.
    val canCall = active && (chat.isGroup || person != null)
    val people = chat.others.size + 1
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) {
        if (person != null) RoundButton(Icons.Outlined.Person, stringResource(R.string.profile)) { onUser(person.username) }
        if (chat.isGroup && chat.amAdmin && people < ChatRepository.MAX_GROUP) {
            RoundButton(Icons.Outlined.PersonAdd, stringResource(R.string.add)) { onAddPeople(chat.id) }
        }
        if (canCall) {
            RoundButton(Icons.Outlined.Call, stringResource(R.string.audio)) { onCall(chat.id, false) }
            RoundButton(Icons.Outlined.Videocam, stringResource(R.string.video)) { onCall(chat.id, true) }
        }
        RoundButton(
            if (chat.isMuted) Icons.Outlined.NotificationsOff else Icons.Outlined.Notifications,
            stringResource(if (chat.isMuted) R.string.unmute_chat else R.string.mute_chat),
            enabled = enabled,
        ) { onMute(!chat.isMuted) }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .width(64.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 4.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(48.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
        ) { Icon(icon, contentDescription = null) }
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
private fun DangerRow(label: String, enabled: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    )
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
