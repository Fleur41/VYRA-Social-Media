package com.vyra.feature.auri

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import com.vyra.core.data.AuriSession
import com.vyra.core.data.AuriStatus
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import com.vyra.core.ui.timeAgo

/** Earlier conversations, to carry on with or delete. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HistorySheet(viewModel: AuriViewModel, currentId: String?, onDismiss: () -> Unit) {
    val sessions = viewModel.sessions.collectAsLazyPagingItems()
    // Shows conversations started since the list was last opened.
    LaunchedEffect(Unit) { sessions.refresh() }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            stringResource(R.string.history),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp).semantics { heading() },
        )
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp).navigationBarsPadding()) {
            pagingStatus(sessions) {
                Text(
                    stringResource(R.string.history_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            items(sessions.itemCount, key = { index -> sessions.peek(index)?.id ?: index }) { index ->
                val session = sessions[index] ?: return@items
                SessionRow(
                    session = session,
                    isCurrent = session.id == currentId,
                    onOpen = {
                        viewModel.open(session)
                        onDismiss()
                    },
                    onDelete = { deleting = session.id },
                )
            }
            pagingFooter(sessions)
        }
    }
    deleting?.let { id ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_conversation_title)) },
            text = { Text(stringResource(R.string.delete_conversation_body)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    (0 until sessions.itemCount).firstNotNullOfOrNull { i -> sessions.peek(i)?.takeIf { it.id == id } }
                        ?.let(viewModel::delete)
                    sessions.refresh()
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun SessionRow(session: AuriSession, isCurrent: Boolean, onOpen: () -> Unit, onDelete: () -> Unit) {
    ListItem(
        headlineContent = { Text(session.title.ifBlank { stringResource(R.string.untitled) }, maxLines = 1) },
        supportingContent = {
            val time = session.lastMessageAt?.let { timeAgo(it) }.orEmpty()
            Text(if (isCurrent) stringResource(R.string.current_conversation, time) else time)
        },
        trailingContent = {
            IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, stringResource(R.string.delete)) }
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.clickable(onClick = onOpen),
    )
}

/** What AURI may do: on or off, keeping conversations, personal suggestions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsSheet(viewModel: AuriViewModel, onDismiss: () -> Unit) {
    LaunchedEffect(Unit) { viewModel.loadSettings() }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var deletingAll by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Text(
                stringResource(R.string.auri_settings),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp).semantics { heading() },
            )
            val current = settings
            if (current == null) {
                LoadingRow()
            } else {
                Toggle(R.string.setting_on, R.string.setting_on_body, current.isEnabled) { viewModel.updateSettings(enabled = it) }
                Toggle(R.string.setting_history, R.string.setting_history_body, current.saveHistory) {
                    viewModel.updateSettings(saveHistory = it)
                }
                Toggle(R.string.setting_personal, R.string.setting_personal_body, current.personalization) {
                    viewModel.updateSettings(personalization = it)
                }
            }
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.delete_history), color = MaterialTheme.colorScheme.error) },
                supportingContent = { Text(stringResource(R.string.delete_history_body)) },
                leadingContent = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                modifier = Modifier.clickable(role = Role.Button) { deletingAll = true },
            )
        }
    }
    if (deletingAll) {
        AlertDialog(
            onDismissRequest = { deletingAll = false },
            title = { Text(stringResource(R.string.delete_history_title)) },
            text = { Text(stringResource(R.string.delete_history_body)) },
            confirmButton = {
                TextButton(onClick = {
                    deletingAll = false
                    viewModel.deleteHistory()
                    onDismiss()
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deletingAll = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun Toggle(title: Int, body: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(title)) },
        supportingContent = { Text(stringResource(body)) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.clickable(role = Role.Switch) { onChange(!checked) },
    )
}

/** Transparency: whether a real AI answers, today's limit, and exactly what AURI is told. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AboutSheet(viewModel: AuriViewModel, status: AuriStatus?, onDismiss: () -> Unit) {
    LaunchedEffect(Unit) { viewModel.loadContext() }
    val context by viewModel.context.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding(),
        ) {
            Text(stringResource(R.string.about_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            if (status != null && status.isAvailable) {
                Text(stringResource(if (status.isDemo) R.string.about_demo else R.string.about_ai), style = MaterialTheme.typography.bodyMedium)
                Text(
                    pluralStringResource(R.plurals.about_usage, status.requestsLimit, status.requestsLeft, status.requestsLimit),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text(stringResource(R.string.about_told), style = MaterialTheme.typography.titleSmall)
            val current = context
            if (current == null) {
                LoadingRow()
            } else {
                Text(current.context.ifBlank { stringResource(R.string.about_nothing) }, style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.about_never), style = MaterialTheme.typography.titleSmall)
                current.neverUsed.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
            }
            Text(
                stringResource(R.string.about_drafts),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 16.dp),
            )
        }
    }
}
