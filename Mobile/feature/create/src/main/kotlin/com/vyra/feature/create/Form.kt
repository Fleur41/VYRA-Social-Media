package com.vyra.feature.create

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vyra.core.common.AppError
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.text

/** A screen for making or changing one thing. Leaving asks first if something would be lost. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FormScreen(
    @StringRes title: Int,
    hasChanges: Boolean,
    done: Boolean,
    onClose: () -> Unit,
    /** Set where leaving can keep what was made. */
    drafts: DraftChoice? = null,
    /** Space around and between the parts; 0 for screens that lay out their own edges. */
    spacing: Dp = 16.dp,
    /** Stays at the bottom, above the keyboard, while the rest scrolls. */
    bottomBar: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    var discarding by rememberSaveable { mutableStateOf(false) }
    val busy = drafts?.busy == true
    val leave = {
        when {
            // It's being kept, and closes by itself in a moment.
            busy -> Unit
            hasChanges -> discarding = true
            else -> onClose()
        }
    }
    LaunchedEffect(done) { if (done) onClose() }
    BackHandler(enabled = (hasChanges || busy) && !done, onBack = leave)
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(title)) }, navigationIcon = { BackButton(leave) }) },
        bottomBar = { Box(Modifier.imePadding()) { bottomBar() } },
    ) { padding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(spacing),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(spacing),
            content = content,
        )
    }
    if (discarding) LeaveDialog(drafts, onDiscard = onClose, onKeep = { discarding = false })
}

/** The system's picker, opened right away the first time unless it's for a draft: there's nothing to do without a photo or video. */
@Composable
internal fun rememberPicker(type: PickVisualMedia.VisualMediaType, isDraft: Boolean, onPicked: (String) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let { onPicked(it.toString()) } }
    val open = { launcher.launch(PickVisualMediaRequest(type)) }
    var opened by rememberSaveable { mutableStateOf(isDraft) }
    LaunchedEffect(Unit) {
        if (!opened) {
            opened = true
            open()
        }
    }
    return open
}

@Composable
internal fun TextBox(value: String, onChange: (String) -> Unit, @StringRes label: Int, enabled: Boolean, hint: Int? = null) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        supportingText = hint?.let { { Text(stringResource(it)) } },
        enabled = enabled,
        maxLines = 5,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Chips(
    options: List<T>,
    selected: T,
    enabled: Boolean,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                enabled = enabled,
                label = { Text(label(option)) },
            )
        }
    }
}

@Composable
internal fun SwitchRow(@StringRes label: Int, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
    ) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(checked, onCheckedChange = null)
    }
}

/** Share, kept above the keyboard at the bottom, with [status] (what went wrong) above it. */
@Composable
internal fun ShareBar(
    canShare: Boolean,
    sharing: Boolean,
    onShare: () -> Unit,
    @StringRes label: Int = R.string.share,
    status: @Composable () -> Unit = {},
) {
    Column(Modifier.navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        status()
        VyraButton(
            text = stringResource(label),
            onClick = onShare,
            enabled = canShare || sharing,
            loading = sharing,
        )
    }
}

/** The server's reason for a field says more than its general message. */
@Composable
internal fun AppError.reason(): String = (this as? AppError.Api)?.fields?.values?.firstOrNull() ?: text()

@Composable
internal fun FormError(error: AppError) = ErrorMessage(error.reason())

/** How a form keeps drafts. */
internal class DraftChoice(
    /** One that was opened to finish it. */
    val isDraft: Boolean,
    /** Being kept, to share it or as a draft. */
    val busy: Boolean,
    /** `false` for something that couldn't be shared later either. */
    val canSave: Boolean,
    val onSave: () -> Unit,
)

@Composable
internal fun LeaveDialog(drafts: DraftChoice?, onDiscard: () -> Unit, onKeep: () -> Unit) {
    if (drafts?.canSave != true) return DiscardDialog(onDiscard, onKeep)
    AlertDialog(
        onDismissRequest = onKeep,
        title = { Text(stringResource(if (drafts.isDraft) R.string.creation_save_changes_question else R.string.creation_save_question)) },
        text = { Text(stringResource(if (drafts.isDraft) R.string.creation_save_changes_body else R.string.creation_save_body)) },
        // Under each other: three don't fit on one line.
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = {
                    onKeep()
                    drafts.onSave()
                }) { Text(stringResource(R.string.creation_save_draft)) }
                TextButton(onClick = onDiscard) { Text(stringResource(R.string.discard)) }
                TextButton(onClick = onKeep) { Text(stringResource(R.string.keep_editing)) }
            }
        },
    )
}

@Composable
private fun DiscardDialog(onDiscard: () -> Unit, onKeep: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeep,
        title = { Text(stringResource(R.string.discard_question)) },
        text = { Text(stringResource(R.string.discard_body)) },
        confirmButton = { TextButton(onClick = onDiscard) { Text(stringResource(R.string.discard)) } },
        dismissButton = { TextButton(onClick = onKeep) { Text(stringResource(R.string.keep_editing)) } },
    )
}
