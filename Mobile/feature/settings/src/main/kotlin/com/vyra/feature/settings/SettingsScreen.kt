package com.vyra.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vyra.core.data.AuthRepository
import com.vyra.core.datastore.AppPreferences
import com.vyra.core.datastore.ThemeChoice
import com.vyra.core.designsystem.BackButton
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsState(val theme: ThemeChoice = ThemeChoice.DARK, val signingOut: Boolean = false)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferences: AppPreferences,
    private val auth: AuthRepository,
) : ViewModel() {
    private val signingOut = MutableStateFlow(false)

    val state = combine(preferences.theme, signingOut, ::SettingsState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsState())

    fun setTheme(choice: ThemeChoice) {
        viewModelScope.launch { preferences.setTheme(choice) }
    }

    /** The app shows the welcome screen by itself once the session is gone. */
    fun signOut() {
        if (!signingOut.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch { auth.signOut() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onNotifications: () -> Unit,
    onBlocked: () -> Unit,
    onDevices: () -> Unit,
    onPassword: () -> Unit,
    onDeleteAccount: () -> Unit,
    onDownloadData: () -> Unit,
    onLegal: () -> Unit,
    onReportProblem: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirming by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            SectionTitle(stringResource(R.string.theme))
            Column(Modifier.selectableGroup()) {
                ThemeChoice.entries.forEach { choice ->
                    val selected = state.theme == choice
                    ListItem(
                        headlineContent = { Text(stringResource(choice.label)) },
                        leadingContent = { RadioButton(selected, onClick = null) },
                        modifier = Modifier.selectable(selected, role = Role.RadioButton) { viewModel.setTheme(choice) },
                    )
                }
            }
            SectionTitle(stringResource(R.string.account))
            ListItem(
                headlineContent = { Text(stringResource(R.string.notifications)) },
                leadingContent = { Icon(Icons.Outlined.Notifications, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onNotifications),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.blocked_accounts)) },
                leadingContent = { Icon(Icons.Outlined.Block, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onBlocked),
            )
            Entry(R.string.devices, Icons.Outlined.Devices, onDevices)
            Entry(R.string.password_entry, Icons.Outlined.Lock, onPassword)
            Entry(R.string.download_data, Icons.Outlined.Download, onDownloadData)
            ListItem(
                headlineContent = { Text(stringResource(R.string.log_out)) },
                leadingContent = { Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null) },
                trailingContent = if (state.signingOut) {
                    { CircularProgressIndicator() }
                } else {
                    null
                },
                modifier = Modifier.clickable(enabled = !state.signingOut) { confirming = true },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.delete_account), color = MaterialTheme.colorScheme.error) },
                leadingContent = { Icon(Icons.Outlined.DeleteForever, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                modifier = Modifier.clickable(onClick = onDeleteAccount),
            )
            SectionTitle(stringResource(R.string.help_and_legal))
            Entry(R.string.report_problem, Icons.Outlined.BugReport, onReportProblem)
            Entry(R.string.legal, Icons.Outlined.Description, onLegal)
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.log_out_question)) },
            text = { Text(stringResource(R.string.log_out_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        viewModel.signOut()
                    },
                ) { Text(stringResource(R.string.yes)) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.no)) } },
        )
    }
}

@Composable
private fun Entry(label: Int, icon: ImageVector, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(label)) },
        leadingContent = { Icon(icon, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp).semantics { heading() },
    )
}

private val ThemeChoice.label
    get() = when (this) {
        ThemeChoice.DARK -> R.string.theme_dark
        ThemeChoice.LIGHT -> R.string.theme_light
        ThemeChoice.SYSTEM -> R.string.theme_system
    }
