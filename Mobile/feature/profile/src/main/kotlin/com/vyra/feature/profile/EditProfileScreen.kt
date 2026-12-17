package com.vyra.feature.profile

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.common.AppError
import com.vyra.core.data.Account
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow

/**
 * Edit profile, laid out like Instagram's: Done in the top bar, the photo in the middle with "Edit picture" under it,
 * then a row for each field, its name on the left.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditProfileScreen(onClose: () -> Unit, viewModel: EditProfileViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var discarding by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.done) { if (state.done) onClose() }
    val changed = state.changes != null && !state.done
    val leave = { if (changed) discarding = true else onClose() }
    BackHandler(enabled = changed, onBack = leave)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.edit_profile), fontWeight = FontWeight.Bold) },
                navigationIcon = { BackButton(leave) },
                actions = {
                    if (state.saving) {
                        CircularProgressIndicator(Modifier.padding(end = 20.dp).size(24.dp), strokeWidth = 2.dp)
                    } else {
                        // With nothing changed, Done just closes, as on Instagram.
                        TextButton(
                            onClick = { if (changed) viewModel.save() else onClose() },
                            enabled = state.saved != null && (!changed || state.canSave),
                        ) { Text(stringResource(R.string.done), fontWeight = FontWeight.Bold) }
                    }
                },
            )
        },
    ) { padding ->
        val saved = state.saved
        if (saved == null) {
            LoadingRow(Modifier.padding(padding))
            return@Scaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            Picture(saved, state, viewModel)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Fields(state, viewModel)
            // Errors about a field are shown at that field.
            state.error?.let { error ->
                if ((error as? AppError.Api)?.fields?.keys?.any { it in FIELDS } != true) {
                    ErrorMessage(
                        (error as? AppError.Api)?.fields?.values?.firstOrNull() ?: error.text(),
                        Modifier.padding(16.dp),
                    )
                }
            }
            Privacy(state, viewModel)
        }
    }
    if (discarding) {
        AlertDialog(
            onDismissRequest = { discarding = false },
            title = { Text(stringResource(R.string.discard_changes)) },
            confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.discard)) } },
            dismissButton = {
                TextButton(onClick = { discarding = false }) { Text(stringResource(R.string.keep_editing)) }
            },
        )
    }
}

private val FIELDS = setOf("display_name", "username", "bio", "website", "location")
private val LABEL_WIDTH = 96.dp

/** The photo, big and in the middle, with "Edit picture" under it; that opens a short list of what to do. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Picture(saved: Account, state: EditProfileState, viewModel: EditProfileViewModel) {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) viewModel.setPhoto(uri.toString())
    }
    val pick = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
    val enabled = !state.changingPhoto && !state.saving
    var choosing by rememberSaveable { mutableStateOf(false) }
    // Without a photo there's nothing to remove, so the picker opens straight away.
    val edit = { if (saved.avatarUrl == null) pick() else choosing = true }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.clickable(enabled = enabled, onClick = edit)) {
            Avatar(saved.avatarUrl, saved.displayName.ifBlank { saved.username }, 88.dp)
            if (state.changingPhoto) CircularProgressIndicator(Modifier.size(40.dp))
        }
        TextButton(onClick = edit, enabled = enabled) {
            Text(
                stringResource(if (state.changingPhoto) R.string.changing_photo else R.string.edit_picture),
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (state.unreadablePhoto) ErrorMessage(stringResource(R.string.avatar_unreadable), Modifier.padding(horizontal = 16.dp))
    }
    if (choosing) {
        ModalBottomSheet(onDismissRequest = { choosing = false }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                SheetRow(stringResource(R.string.new_picture)) {
                    choosing = false
                    pick()
                }
                SheetRow(stringResource(R.string.remove_picture), MaterialTheme.colorScheme.error) {
                    choosing = false
                    viewModel.removePhoto()
                }
            }
        }
    }
}

@Composable
private fun SheetRow(label: String, color: Color = Color.Unspecified, onClick: () -> Unit) {
    Text(
        label,
        color = color,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 24.dp, vertical = 16.dp),
    )
}

@Composable
private fun Fields(state: EditProfileState, viewModel: EditProfileViewModel) {
    val form = state.form
    val enabled = !state.saving
    FieldRow(
        label = stringResource(R.string.name),
        value = form.displayName,
        onChange = { value -> viewModel.edit { it.copy(displayName = value) } },
        error = state.fieldError("display_name"),
        enabled = enabled,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
    )
    FieldRow(
        label = stringResource(R.string.username),
        value = form.username,
        onChange = { value -> viewModel.edit { it.copy(username = value) } },
        error = state.fieldError("username"),
        hint = stringResource(R.string.username_hint),
        enabled = enabled,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
    )
    FieldRow(
        label = stringResource(R.string.bio),
        value = form.bio,
        onChange = { value -> viewModel.edit { it.copy(bio = value) } },
        error = state.fieldError("bio"),
        hint = "${form.bio.length}/150",
        enabled = enabled,
        singleLine = false,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
    FieldRow(
        label = stringResource(R.string.website),
        value = form.website,
        onChange = { value -> viewModel.edit { it.copy(website = value) } },
        error = state.fieldError("website"),
        enabled = enabled,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
    )
    FieldRow(
        label = stringResource(R.string.location),
        value = form.location,
        onChange = { value -> viewModel.edit { it.copy(location = value) } },
        error = state.fieldError("location"),
        hint = stringResource(R.string.location_hint),
        enabled = enabled,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
    )
}

/** Instagram's field: its name on the left, the text on the right, a thin line under it, and any problem in red. */
@Composable
private fun FieldRow(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    error: String?,
    enabled: Boolean,
    keyboardOptions: KeyboardOptions,
    hint: String? = null,
    singleLine: Boolean = true,
) {
    val focus = remember { FocusRequester() }
    // Tapping anywhere on the row, its name too, puts the cursor in the field.
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, interactionSource = null, indication = null) { focus.requestFocus() }
            .padding(start = 16.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.width(LABEL_WIDTH).padding(top = 14.dp),
        )
        Column(Modifier.weight(1f)) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                enabled = enabled,
                singleLine = singleLine,
                maxLines = if (singleLine) 1 else 4,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = keyboardOptions,
                decorationBox = { field ->
                    Box {
                        if (value.isEmpty()) {
                            Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        field()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .focusRequester(focus)
                    .semantics { contentDescription = label }
                    .padding(top = 14.dp, bottom = 10.dp, end = 16.dp),
            )
            when {
                error != null -> Text(
                    error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 8.dp, end = 16.dp),
                )
                hint != null -> Text(
                    hint,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 8.dp, end = 16.dp),
                )
            }
            HorizontalDivider(color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun Privacy(state: EditProfileState, viewModel: EditProfileViewModel) {
    val form = state.form
    Text(
        stringResource(R.string.account_privacy),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(form.isPrivate, enabled = !state.saving, role = Role.Switch) { value ->
                viewModel.edit { it.copy(isPrivate = value) }
            }
            .padding(horizontal = 16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.private_account))
            Text(
                // Going public lets everyone who asked follow at once: say so before saving.
                stringResource(
                    if (state.saved?.isPrivate == true && !form.isPrivate) {
                        R.string.going_public
                    } else {
                        R.string.private_explained
                    },
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(form.isPrivate, onCheckedChange = null)
    }
}
