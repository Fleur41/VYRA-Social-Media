package com.vyra.feature.settings

import androidx.compose.foundation.clickable
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.HistoryToggleOff
import androidx.compose.material.icons.outlined.Interests
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Stars
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.vyra.core.data.Account
import com.vyra.core.data.AccountRepository
import com.vyra.core.designsystem.Avatar
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.AppLanguage
import com.vyra.core.data.AuthRepository
import com.vyra.core.data.Outbox
import com.vyra.core.datastore.AppPreferences
import com.vyra.core.datastore.ThemeChoice
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.VyraIcons
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsState(
    val theme: ThemeChoice = ThemeChoice.DARK,
    val signingOut: Boolean = false,
    /** Who is signed in, for the card at the top. */
    val account: Account? = null,
    /** Drafts and uploads on this phone, which logging out deletes. */
    val unshared: Int = 0,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferences: AppPreferences,
    private val auth: AuthRepository,
    accounts: AccountRepository,
    outbox: Outbox,
) : ViewModel() {
    private val signingOut = MutableStateFlow(false)

    private val unshared = combine(outbox.drafts, outbox.uploads) { drafts, uploads -> drafts.size + uploads.size }

    val state = combine(preferences.theme, signingOut, accounts.account, unshared, ::SettingsState)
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

/** One row of the list; [value] is what it's set to, shown grey on the right. */
private class Row(@StringRes val label: Int, val icon: ImageVector, val value: String? = null, val onClick: () -> Unit)

private class Section(@StringRes val title: Int, val rows: List<Row>)

/**
 * Settings, laid out like Instagram's "Settings and activity": a search box, then short sections of rows with an
 * icon, the name, what it's set to and an arrow. Log out and Delete account come last, in red.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onNotifications: () -> Unit,
    onCloseFriends: () -> Unit,
    onStoryHidden: () -> Unit,
    onBlocked: () -> Unit,
    onRestricted: () -> Unit,
    onMuted: () -> Unit,
    onDevices: () -> Unit,
    onSecurityActivity: () -> Unit,
    onAccountStatus: () -> Unit,
    onPassword: () -> Unit,
    onTwoFactor: () -> Unit,
    onEmail: () -> Unit,
    onInterests: () -> Unit,
    onActivity: () -> Unit,
    onTimeSpent: () -> Unit,
    onSaved: () -> Unit,
    onArchive: () -> Unit,
    onLanguage: () -> Unit,
    onPrivacy: () -> Unit,
    onDeleteAccount: () -> Unit,
    onDownloadData: () -> Unit,
    onLegal: () -> Unit,
    onReportProblem: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirming by rememberSaveable { mutableStateOf(false) }
    var choosingTheme by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val sections = listOf(
        Section(
            R.string.your_account,
            listOf(
                Row(R.string.email, Icons.Outlined.MailOutline, onClick = onEmail),
                Row(R.string.password_entry, Icons.Outlined.Lock, onClick = onPassword),
                Row(R.string.tfa_title, Icons.Outlined.VerifiedUser, onClick = onTwoFactor),
                Row(R.string.devices, Icons.Outlined.Devices, onClick = onDevices),
                Row(R.string.security_activity, Icons.Outlined.History, onClick = onSecurityActivity),
                Row(R.string.account_status, Icons.Outlined.Shield, onClick = onAccountStatus),
            ),
        ),
        Section(
            R.string.how_you_use,
            listOf(
                Row(R.string.notifications, Icons.Outlined.Notifications, onClick = onNotifications),
                Row(R.string.theme, Icons.Outlined.DarkMode, stringResource(state.theme.label)) { choosingTheme = true },
                Row(R.string.app_language, Icons.Outlined.Language, languageName(AppLanguage.chosen(LocalContext.current)), onClick = onLanguage),
                Row(R.string.interests, Icons.Outlined.Interests, onClick = onInterests),
                Row(R.string.activity_entry, Icons.Outlined.History, onClick = onActivity),
                Row(R.string.time_spent, Icons.Outlined.Schedule, onClick = onTimeSpent),
                Row(R.string.saved_entry, VyraIcons.Save, onClick = onSaved),
                Row(R.string.archive_entry, Icons.Outlined.Archive, onClick = onArchive),
            ),
        ),
        Section(
            R.string.who_can_see,
            listOf(
                Row(R.string.privacy, Icons.Outlined.PrivacyTip, onClick = onPrivacy),
                Row(R.string.audience_close_friends, Icons.Outlined.Stars, onClick = onCloseFriends),
                Row(R.string.hide_story_from, Icons.Outlined.HistoryToggleOff, onClick = onStoryHidden),
                Row(R.string.restricted_accounts, Icons.Outlined.PersonOff, onClick = onRestricted),
                Row(R.string.blocked_accounts, Icons.Outlined.Block, onClick = onBlocked),
            ),
        ),
        Section(R.string.what_you_see, listOf(Row(R.string.muted_accounts, Icons.Outlined.VisibilityOff, onClick = onMuted))),
        Section(R.string.your_data, listOf(Row(R.string.download_data, Icons.Outlined.Download, onClick = onDownloadData))),
        Section(
            R.string.more_info,
            listOf(
                Row(R.string.report_problem, Icons.Outlined.BugReport, onClick = onReportProblem),
                Row(R.string.legal, Icons.Outlined.Description, onClick = onLegal),
            ),
        ),
    )
    // Rows are found by their name, as typed in any case.
    val labels = sections.flatMap { it.rows }.associateWith { stringResource(it.label) }
    val shown = sections
        .map { section -> Section(section.title, section.rows.filter { labels.getValue(it).contains(query.trim(), ignoreCase = true) }) }
        .filter { it.rows.isNotEmpty() }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_and_activity), fontWeight = FontWeight.Bold) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState())) {
            SearchBox(query) { query = it }
            if (query.isBlank()) state.account?.let { AccountCard(it) }
            shown.forEach { section ->
                SectionTitle(stringResource(section.title))
                section.rows.forEach { row -> SettingsRow(labels.getValue(row), row.icon, row.value, onClick = row.onClick) }
                HorizontalDivider(Modifier.padding(top = 8.dp), thickness = 6.dp, color = MaterialTheme.colorScheme.surfaceContainer)
            }
            if (shown.isEmpty()) {
                Text(
                    stringResource(R.string.no_settings_found),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            if (query.isBlank()) {
                SectionTitle(stringResource(R.string.login_section))
                PlainRow(
                    stringResource(R.string.log_out),
                    MaterialTheme.colorScheme.error,
                    busy = state.signingOut,
                    enabled = !state.signingOut,
                ) { confirming = true }
                PlainRow(stringResource(R.string.delete_account), MaterialTheme.colorScheme.error, onClick = onDeleteAccount)
            }
        }
    }
    if (choosingTheme) ThemeSheet(state.theme, viewModel::setTheme) { choosingTheme = false }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.log_out_question)) },
            text = {
                val count = state.unshared
                Text(
                    if (count == 0) stringResource(R.string.log_out_body) else pluralStringResource(R.plurals.log_out_unshared, count, count),
                )
            },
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
private fun SearchBox(query: String, onQuery: (String) -> Unit) {
    TextField(
        value = query,
        onValueChange = onQuery,
        placeholder = { Text(stringResource(R.string.search_settings)) },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** Who is signed in, as Instagram shows its account card at the top. */
@Composable
private fun AccountCard(account: Account) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(12.dp),
    ) {
        Avatar(account.avatarUrl, account.displayName.ifBlank { account.username }, 48.dp)
        Column(Modifier.weight(1f)) {
            Text(account.displayName.ifBlank { account.username }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                stringResource(R.string.signed_in_as, account.username),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingsRow(label: String, icon: ImageVector, value: String?, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
    ) {
        Icon(icon, contentDescription = null)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        value?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A row that's only words, like Instagram's Log out. */
@Composable
private fun PlainRow(label: String, color: Color, busy: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
    ) {
        Text(label, color = color, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeSheet(selected: ThemeChoice, onSelect: (ThemeChoice) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.selectableGroup().padding(bottom = 24.dp)) {
            Text(
                stringResource(R.string.theme),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
            )
            ThemeChoice.entries.forEach { choice ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .selectable(selected == choice, role = Role.RadioButton) {
                            onSelect(choice)
                            onDismiss()
                        }
                        .padding(horizontal = 16.dp),
                ) {
                    Text(stringResource(choice.label), Modifier.weight(1f))
                    RadioButton(selected == choice, onClick = null)
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
    )
}

private val ThemeChoice.label
    get() = when (this) {
        ThemeChoice.DARK -> R.string.theme_dark
        ThemeChoice.LIGHT -> R.string.theme_light
        ThemeChoice.SYSTEM -> R.string.theme_system
    }
