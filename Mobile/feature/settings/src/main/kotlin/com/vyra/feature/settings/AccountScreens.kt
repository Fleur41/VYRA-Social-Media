package com.vyra.feature.settings

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PhoneIphone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.common.AppError
import com.vyra.core.data.DeviceDetails
import com.vyra.core.data.ExportStatus
import com.vyra.core.data.ProblemCategory
import com.vyra.core.data.ProblemReport
import com.vyra.core.data.ProblemStatus
import com.vyra.core.data.SignedInDevice
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.VyraTextField
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import com.vyra.core.ui.timeAgo

/** A screen in Settings with a title, a back button and a snackbar for [error]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsPage(
    title: String,
    onBack: () -> Unit,
    error: AppError? = null,
    onErrorShown: () -> Unit = {},
    content: @Composable (Modifier) -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    val errorText = error?.text()
    LaunchedEffect(errorText) {
        if (errorText != null) {
            snackbar.showSnackbar(errorText)
            onErrorShown()
        }
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = { Text(title) }, navigationIcon = { BackButton(onBack) }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding -> content(Modifier.fillMaxSize().padding(padding).imePadding()) }
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, modifier = modifier)
}

@Composable
private fun FormColumn(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        content = content,
    )
}

// ---------------------------------------------------------------------------
// Where you're signed in
// ---------------------------------------------------------------------------

@Composable
fun DevicesScreen(onBack: () -> Unit, viewModel: DevicesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var ending by remember { mutableStateOf<SignedInDevice?>(null) }
    var endingAll by rememberSaveable { mutableStateOf(false) }
    val devices = state.devices
    SettingsPage(
        stringResource(R.string.devices),
        onBack,
        error = state.error.takeIf { devices != null },
        onErrorShown = viewModel::dismissError,
    ) { modifier ->
        when {
            devices == null && state.loading -> LoadingRow(modifier)
            devices == null -> ScreenMessage(
                stringResource(R.string.devices_not_loaded),
                state.error?.text().orEmpty(),
                modifier,
                onRetry = viewModel::load,
            )
            else -> LazyColumn(modifier) {
                item { Note(stringResource(R.string.devices_note), Modifier.padding(16.dp)) }
                items(devices, key = { it.id }) { device -> DeviceRow(device, onSignOut = { ending = device }) }
                item {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    OutlinedButton(
                        onClick = { endingAll = true },
                        enabled = !state.loading,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    ) { Text(stringResource(R.string.sign_out_everywhere)) }
                    Note(stringResource(R.string.sign_out_everywhere_note), Modifier.padding(horizontal = 16.dp))
                }
            }
        }
    }
    ending?.let { device ->
        AlertDialog(
            onDismissRequest = { ending = null },
            title = { Text(stringResource(R.string.sign_out_device_question, device.label())) },
            text = { Text(stringResource(R.string.sign_out_device_body)) },
            confirmButton = {
                TextButton(onClick = {
                    ending = null
                    viewModel.signOut(device)
                }) { Text(stringResource(R.string.sign_out)) }
            },
            dismissButton = { TextButton(onClick = { ending = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (endingAll) {
        AlertDialog(
            onDismissRequest = { endingAll = false },
            title = { Text(stringResource(R.string.sign_out_everywhere_question)) },
            text = { Text(stringResource(R.string.sign_out_everywhere_note)) },
            confirmButton = {
                TextButton(onClick = {
                    endingAll = false
                    viewModel.signOutEverywhere()
                }) { Text(stringResource(R.string.sign_out)) }
            },
            dismissButton = { TextButton(onClick = { endingAll = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun SignedInDevice.label() = name.ifBlank { stringResource(R.string.unknown_device) }

@Composable
private fun DeviceRow(device: SignedInDevice, onSignOut: () -> Unit) {
    val details = listOfNotNull(
        if (device.isThisDevice) stringResource(R.string.this_device) else device.lastSeenAt?.let { stringResource(R.string.active_ago, timeAgo(it)) },
        device.appVersion.takeIf { it.isNotBlank() }?.let { stringResource(R.string.app_version, it) },
        device.ipAddress,
    ).joinToString(" · ")
    ListItem(
        headlineContent = { Text(device.label()) },
        supportingContent = {
            Column {
                Text(details)
                Text(stringResource(R.string.signed_in_ago, timeAgo(device.signedInAt)))
            }
        },
        leadingContent = {
            Icon(
                when (device.platform) {
                    "android" -> Icons.Outlined.Android
                    "ios" -> Icons.Outlined.PhoneIphone
                    else -> Icons.Outlined.Language
                },
                contentDescription = null,
            )
        },
        trailingContent = if (device.isThisDevice) {
            null
        } else {
            { TextButton(onClick = onSignOut) { Text(stringResource(R.string.sign_out)) } }
        },
    )
}

// ---------------------------------------------------------------------------
// Password
// ---------------------------------------------------------------------------

@Composable
fun PasswordScreen(onBack: () -> Unit, viewModel: PasswordViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val hasPassword = state.hasPassword
    SettingsPage(
        stringResource(if (hasPassword == false) R.string.set_password else R.string.change_password),
        onBack,
        error = state.error.general("current_password", "new_password").takeIf { hasPassword != null },
    ) { modifier ->
        when {
            state.done -> ScreenMessage(stringResource(R.string.password_changed), stringResource(R.string.password_changed_body), modifier)
            hasPassword == null && state.error == null -> LoadingRow(modifier)
            hasPassword == null -> ScreenMessage(stringResource(R.string.not_loaded), state.error?.text().orEmpty(), modifier, onRetry = viewModel::load)
            else -> FormColumn(modifier) {
                Note(stringResource(if (hasPassword) R.string.change_password_note else R.string.set_password_note))
                if (hasPassword) {
                    VyraTextField(
                        state.current,
                        viewModel::onCurrent,
                        stringResource(R.string.current_password),
                        error = state.error.field("current_password"),
                        autofill = ContentType.Password,
                        password = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                }
                VyraTextField(
                    state.new,
                    viewModel::onNew,
                    stringResource(R.string.new_password),
                    error = state.error.field("new_password"),
                    hint = stringResource(R.string.new_password_hint),
                    autofill = ContentType.NewPassword,
                    password = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                VyraButton(
                    stringResource(if (hasPassword) R.string.change_password else R.string.set_password),
                    viewModel::save,
                    enabled = state.canSave,
                    loading = state.saving,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Delete account
// ---------------------------------------------------------------------------

@Composable
fun DeleteAccountScreen(
    onBack: () -> Unit,
    onSetPassword: () -> Unit,
    onDownloadData: () -> Unit,
    viewModel: DeleteAccountViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirming by rememberSaveable { mutableStateOf(false) }
    val hasPassword = state.hasPassword
    SettingsPage(stringResource(R.string.delete_account), onBack, error = state.error.general("password").takeIf { hasPassword != null }) { modifier ->
        when {
            hasPassword == null && state.error == null -> LoadingRow(modifier)
            hasPassword == null -> ScreenMessage(stringResource(R.string.not_loaded), state.error?.text().orEmpty(), modifier, onRetry = viewModel::load)
            else -> FormColumn(modifier) {
                Text(stringResource(R.string.delete_account_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                Note(stringResource(R.string.delete_account_body))
                Text(stringResource(R.string.delete_kept_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
                Note(stringResource(R.string.delete_kept_body))
                TextButton(onClick = onDownloadData) { Text(stringResource(R.string.download_data_first)) }
                if (hasPassword) {
                    VyraTextField(
                        state.password,
                        viewModel::onPassword,
                        stringResource(R.string.password),
                        error = state.error.field("password"),
                        hint = stringResource(R.string.delete_password_hint),
                        autofill = ContentType.Password,
                        password = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                    OutlinedButton(
                        onClick = { confirming = true },
                        enabled = state.canDelete,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(if (state.deleting) R.string.deleting else R.string.delete_account)) }
                } else {
                    // The server confirms with a password, which accounts made with Google don't have yet.
                    Note(stringResource(R.string.delete_needs_password))
                    VyraButton(stringResource(R.string.set_password), onSetPassword, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.delete_account_question)) },
            text = { Text(stringResource(R.string.delete_account_final)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        viewModel.delete()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.delete_for_good)) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

// ---------------------------------------------------------------------------
// Download your data
// ---------------------------------------------------------------------------

@Composable
fun DataExportScreen(onBack: () -> Unit, onSetPassword: () -> Unit, viewModel: DataExportViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val uris = LocalUriHandler.current
    val context = LocalContext.current
    // A copy is prepared in the background, so coming back shows where it's at.
    var shown by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (shown) viewModel.load()
        shown = true
        onPauseOrDispose {}
    }
    SettingsPage(
        stringResource(R.string.download_data),
        onBack,
        error = state.error.general("password").takeIf { state.loaded },
        onErrorShown = viewModel::dismissError,
    ) { modifier ->
        when {
            !state.loaded && state.error == null -> LoadingRow(modifier)
            !state.loaded -> ScreenMessage(stringResource(R.string.not_loaded), state.error?.text().orEmpty(), modifier, onRetry = viewModel::load)
            else -> FormColumn(modifier) {
                Note(stringResource(R.string.download_data_note))
                val latest = state.latest
                when (latest?.status) {
                    ExportStatus.PREPARING -> {
                        Text(stringResource(R.string.export_preparing), style = MaterialTheme.typography.titleMedium)
                        Note(stringResource(R.string.export_preparing_note))
                        OutlinedButton(onClick = viewModel::load, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.check_again)) }
                    }
                    ExportStatus.READY -> {
                        Text(stringResource(R.string.export_ready), style = MaterialTheme.typography.titleMedium)
                        val size = latest.sizeBytes?.let { android.text.format.Formatter.formatShortFileSize(context, it) }
                        val until = latest.expiresAt?.let { java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).format(it.atZone(java.time.ZoneId.systemDefault())) }
                        Note(listOfNotNull(size, until?.let { stringResource(R.string.export_until, it) }).joinToString(" · "))
                        Note(stringResource(R.string.export_private_note))
                        latest.downloadUrl?.let { url ->
                            var started by rememberSaveable(url) { mutableStateOf(false) }
                            VyraButton(
                                stringResource(if (started) R.string.downloading else R.string.download),
                                {
                                    // Straight to Downloads, with the phone's own progress; a browser would be one more step.
                                    if (context.download(url)) started = true else runCatching { uris.openUri(url) }
                                },
                                enabled = !started,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (started) Note(stringResource(R.string.download_started))
                        }
                    }
                    ExportStatus.FAILED -> Note(stringResource(R.string.export_failed))
                    ExportStatus.EXPIRED, null -> Unit
                }
                // A new copy can be asked for unless one is on its way.
                if (latest?.status != ExportStatus.PREPARING) {
                    if (state.hasPassword == true) {
                        VyraTextField(
                            state.password,
                            viewModel::onPassword,
                            stringResource(R.string.password),
                            error = state.error.field("password"),
                            hint = stringResource(R.string.delete_password_hint),
                            autofill = ContentType.Password,
                            password = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        )
                        val ask = if (latest?.status == ExportStatus.READY) R.string.request_new_export else R.string.request_export
                        if (latest?.status == ExportStatus.READY) {
                            OutlinedButton(onClick = viewModel::request, enabled = state.canRequest, modifier = Modifier.fillMaxWidth()) { Text(stringResource(ask)) }
                        } else {
                            VyraButton(stringResource(ask), viewModel::request, enabled = state.canRequest, loading = state.requesting, modifier = Modifier.fillMaxWidth())
                        }
                        Note(stringResource(R.string.export_once_a_day))
                    } else {
                        Note(stringResource(R.string.export_needs_password))
                        VyraButton(stringResource(R.string.set_password), onSetPassword, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

/**
 * Saves the copy to Downloads. `false` if the phone can't, for example Android 9 and older
 * without the storage permission, and then a browser downloads it instead.
 */
private fun android.content.Context.download(url: String): Boolean = runCatching {
    val manager = getSystemService(android.app.DownloadManager::class.java) ?: return false
    val request = android.app.DownloadManager.Request(url.toUri())
        .setTitle(getString(R.string.download_title))
        .setMimeType("application/zip")
        .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, "vyra-data.zip")
    manager.enqueue(request)
}.isSuccess

// ---------------------------------------------------------------------------
// Legal
// ---------------------------------------------------------------------------

@Composable
fun LegalScreen(onBack: () -> Unit, viewModel: LegalViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val uris = LocalUriHandler.current
    val documents = state.documents
    SettingsPage(stringResource(R.string.legal), onBack) { modifier ->
        when {
            documents == null && state.error == null -> LoadingRow(modifier)
            documents == null -> ScreenMessage(stringResource(R.string.not_loaded), state.error?.text().orEmpty(), modifier, onRetry = viewModel::load)
            else -> LazyColumn(modifier) {
                items(documents, key = { it.id }) { document ->
                    ListItem(
                        headlineContent = { Text(document.title) },
                        supportingContent = document.changes.takeIf { it.isNotBlank() }?.let { { Text(it) } },
                        modifier = Modifier.clickable { runCatching { uris.openUri(document.url) } },
                    )
                }
            }
        }
    }
}

/**
 * Asks to accept new versions of the terms before going on. It can't be dismissed: the
 * person can read them, accept, or leave the app.
 */
@Composable
fun NewTermsDialog(viewModel: LegalViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (state.pending.isEmpty()) return
    val uris = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.new_terms_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.new_terms_body))
                state.pending.forEach { document ->
                    TextButton(onClick = { runCatching { uris.openUri(document.url) } }) { Text(document.title) }
                    if (document.changes.isNotBlank()) Note(document.changes)
                }
                state.error?.let { Text(it.text(), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = viewModel::accept, enabled = !state.accepting) { Text(stringResource(R.string.accept)) }
        },
    )
}

// ---------------------------------------------------------------------------
// Report a problem
// ---------------------------------------------------------------------------

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ReportProblemScreen(onBack: () -> Unit, onReports: () -> Unit, viewModel: ProblemViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    SettingsPage(stringResource(R.string.report_problem), onBack, error = state.error.general("description")) { modifier ->
        if (state.sent) {
            Column(modifier) {
                ScreenMessage(stringResource(R.string.problem_sent), stringResource(R.string.problem_sent_body), Modifier.weight(1f))
                OutlinedButton(onClick = onReports, modifier = Modifier.fillMaxWidth().padding(16.dp)) { Text(stringResource(R.string.your_reports)) }
            }
            return@SettingsPage
        }
        FormColumn(modifier) {
            Text(stringResource(R.string.problem_kind), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProblemCategory.entries.forEach { category ->
                    FilterChip(
                        selected = state.category == category,
                        onClick = { viewModel.onCategory(category) },
                        label = { Text(stringResource(category.label)) },
                    )
                }
            }
            OutlinedTextField(
                state.description,
                viewModel::onDescription,
                label = { Text(stringResource(R.string.problem_description)) },
                isError = state.error.field("description") != null,
                supportingText = {
                    Text(state.error.field("description") ?: stringResource(R.string.problem_description_hint))
                },
                minLines = 5,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
            Note(stringResource(R.string.problem_device_note, Build.MODEL.orEmpty(), Build.VERSION.RELEASE.orEmpty()))
            VyraButton(
                stringResource(R.string.send),
                { viewModel.send(DeviceDetails(Build.MODEL.orEmpty(), "Android ${Build.VERSION.RELEASE}")) },
                enabled = state.canSend,
                loading = state.sending,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = onReports, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.your_reports)) }
        }
    }
}

@Composable
fun ProblemsScreen(onBack: () -> Unit, viewModel: ProblemViewModel = hiltViewModel()) {
    val reports = viewModel.reports.collectAsLazyPagingItems()
    SettingsPage(stringResource(R.string.your_reports), onBack) { modifier ->
        LazyColumn(modifier) {
            pagingStatus(reports) { Note(stringResource(R.string.no_reports), Modifier.padding(24.dp)) }
            items(reports.itemCount, key = reports.itemKey { it.id }) { index ->
                reports[index]?.let { ProblemCard(it) }
            }
            pagingFooter(reports)
        }
    }
}

@Composable
private fun ProblemCard(report: ProblemReport) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "${stringResource(report.category.label)} · ${stringResource(report.status.label)} · ${timeAgo(report.createdAt)}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(report.description, maxLines = 4)
            if (report.reply.isNotBlank()) {
                Text(stringResource(R.string.vyra_replied), style = MaterialTheme.typography.titleSmall)
                Text(report.reply)
            }
        }
    }
}

private val ProblemCategory.label
    get() = when (this) {
        ProblemCategory.BUG -> R.string.problem_bug
        ProblemCategory.ACCOUNT -> R.string.problem_account
        ProblemCategory.PRIVACY -> R.string.problem_privacy
        ProblemCategory.FEEDBACK -> R.string.problem_feedback
        ProblemCategory.OTHER -> R.string.problem_other
    }

private val ProblemStatus.label
    get() = when (this) {
        ProblemStatus.OPEN -> R.string.status_open
        ProblemStatus.IN_PROGRESS -> R.string.status_in_progress
        ProblemStatus.CLOSED -> R.string.status_closed
    }
