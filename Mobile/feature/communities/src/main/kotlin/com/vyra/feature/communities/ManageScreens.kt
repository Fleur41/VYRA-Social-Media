package com.vyra.feature.communities

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.SwapHoriz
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.common.AppError
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.reason
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow

/** Shows what didn't work, once. */
@Composable
internal fun ErrorSnackbar(error: AppError?, snackbar: SnackbarHostState, onShown: () -> Unit) {
    val text = error?.text()
    LaunchedEffect(text) {
        if (text != null) {
            snackbar.showSnackbar(text)
            onShown()
        }
    }
}

/** Everything for running a community, by what the viewer's role allows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManageCommunityScreen(
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onMembers: (String) -> Unit,
    onRequests: (String) -> Unit,
    onBanned: (String) -> Unit,
    onRemovedPosts: (String) -> Unit,
    onLog: (String) -> Unit,
    onHandOver: (String) -> Unit,
    onDeleted: () -> Unit,
    viewModel: ManageCommunityViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var deleting by rememberSaveable { mutableStateOf(false) }
    ErrorSnackbar(state.error, snackbar, viewModel::dismissError)
    LifecycleResumeEffect(Unit) {
        viewModel.load()
        onPauseOrDispose { }
    }
    LaunchedEffect(state.deleted) { if (state.deleted) onDeleted() }
    val community = state.community
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.community_manage), fontWeight = FontWeight.Bold) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        when {
            community == null && state.loadError != null -> ScreenMessage(
                title = stringResource(R.string.community_failed),
                body = state.loadError!!.text(),
                onRetry = viewModel::load,
                modifier = Modifier.padding(padding),
            )
            community == null -> LoadingRow(Modifier.padding(padding))
            // Someone took the role away in the meantime.
            !community.canModerate -> ScreenMessage(
                title = community.name,
                body = stringResource(R.string.community_not_team),
                modifier = Modifier.padding(padding),
            )
            else -> Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
                val slug = community.slug
                if (community.canEdit) ManageRow(R.string.community_edit, Icons.Outlined.Edit) { onEdit(slug) }
                ManageRow(R.string.community_members, Icons.Outlined.Group) { onMembers(slug) }
                if (community.isPrivate) ManageRow(R.string.join_requests, Icons.Outlined.PersonAdd) { onRequests(slug) }
                ManageRow(R.string.community_banned, Icons.Outlined.Block) { onBanned(slug) }
                ManageRow(R.string.community_removed_posts, Icons.Outlined.RestoreFromTrash) { onRemovedPosts(slug) }
                ManageRow(R.string.community_log, Icons.Outlined.History) { onLog(slug) }
                if (community.isOwner) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    ManageRow(R.string.community_hand_over, Icons.Outlined.SwapHoriz) { onHandOver(slug) }
                    ManageRow(
                        R.string.community_delete,
                        Icons.Outlined.Delete,
                        color = MaterialTheme.colorScheme.error,
                        enabled = !state.deleting,
                    ) { deleting = true }
                }
            }
        }
    }
    if (deleting && community != null) {
        DeleteDialog(community.name, onDismiss = { deleting = false }) {
            deleting = false
            viewModel.delete()
        }
    }
}

@Composable
private fun ManageRow(
    @StringRes label: Int,
    icon: ImageVector,
    color: Color = Color.Unspecified,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
    ) {
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Icon(icon, contentDescription = null, tint = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurface else color)
        Text(stringResource(label), color = color, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = muted)
    }
}

/** It can't be undone, so the name is typed to be sure. */
@Composable
private fun DeleteDialog(name: String, onDismiss: () -> Unit, onDelete: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.community_delete_question, name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.community_delete_body))
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    label = { Text(stringResource(R.string.community_delete_type)) },
                    placeholder = { Text(name) },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            val sure = typed.trim().equals(name.trim(), ignoreCase = true)
            TextButton(onClick = onDelete, enabled = sure) {
                Text(stringResource(R.string.delete), color = if (sure) MaterialTheme.colorScheme.error else Color.Unspecified)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditCommunityScreen(onClose: () -> Unit, viewModel: EditCommunityViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var discarding by rememberSaveable { mutableStateOf(false) }
    var opening by rememberSaveable { mutableStateOf(false) }
    val leave = { if (state.changes != null && !state.saved) discarding = true else onClose() }
    BackHandler { if (!state.saving) leave() }
    LaunchedEffect(state.saved) { if (state.saved) onClose() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.community_edit)) },
                navigationIcon = {
                    IconButton(onClick = leave, enabled = !state.saving) { Icon(Icons.Filled.Close, stringResource(R.string.cancel)) }
                },
            )
        },
    ) { padding ->
        when {
            state.community == null && state.loadError != null -> ScreenMessage(
                title = stringResource(R.string.community_failed),
                body = state.loadError!!.text(),
                onRetry = viewModel::load,
                modifier = Modifier.padding(padding),
            )
            state.community == null -> LoadingRow(Modifier.padding(padding))
            else -> Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            ) {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = viewModel::onName,
                    label = { Text(stringResource(R.string.community_name)) },
                    singleLine = true,
                    enabled = !state.saving,
                    modifier = Modifier.fillMaxWidth(),
                )
                DetailsFields(
                    description = state.description,
                    rules = state.rules,
                    topics = state.topics,
                    isPrivate = state.isPrivate,
                    enabled = !state.saving,
                    onDescription = viewModel::onDescription,
                    onRules = viewModel::onRules,
                    onTopics = viewModel::onTopics,
                    onPrivate = viewModel::onPrivate,
                )
                state.error?.let { ErrorMessage(it.reason()) }
                VyraButton(
                    text = stringResource(R.string.community_save),
                    onClick = { if (state.opensUp) opening = true else viewModel.save() },
                    enabled = state.canSave,
                    loading = state.saving,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    if (discarding) {
        AlertDialog(
            onDismissRequest = { discarding = false },
            title = { Text(stringResource(R.string.community_discard_question)) },
            confirmButton = {
                TextButton(onClick = onClose) { Text(stringResource(R.string.community_discard), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { discarding = false }) { Text(stringResource(R.string.community_keep_editing)) } },
        )
    }
    if (opening) {
        AlertDialog(
            onDismissRequest = { opening = false },
            title = { Text(stringResource(R.string.community_open_question)) },
            text = { Text(stringResource(R.string.community_open_body)) },
            confirmButton = {
                TextButton(onClick = { opening = false; viewModel.save() }) { Text(stringResource(R.string.community_open_confirm)) }
            },
            dismissButton = { TextButton(onClick = { opening = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
