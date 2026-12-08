package com.vyra.feature.profile

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.common.AppError
import com.vyra.core.data.Account
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.VyraTextField
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow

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
            TopAppBar(title = { Text(stringResource(R.string.edit_profile)) }, navigationIcon = { BackButton(leave) })
        },
    ) { padding ->
        val saved = state.saved
        if (saved == null) {
            LoadingRow(Modifier.padding(padding))
            return@Scaffold
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            PhotoRow(saved, state, viewModel)
            Fields(state, viewModel)
            // Errors about a field are shown at that field.
            state.error?.let { error ->
                if ((error as? AppError.Api)?.fields?.keys?.any { it in FIELDS } != true) {
                    ErrorMessage((error as? AppError.Api)?.fields?.values?.firstOrNull() ?: error.text())
                }
            }
            VyraButton(
                text = stringResource(R.string.save),
                onClick = viewModel::save,
                enabled = state.canSave || state.saving,
                loading = state.saving,
            )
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

@Composable
private fun PhotoRow(saved: Account, state: EditProfileState, viewModel: EditProfileViewModel) {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) viewModel.setPhoto(uri.toString())
    }
    val enabled = !state.changingPhoto && !state.saving
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Avatar(saved.avatarUrl, saved.displayName.ifBlank { saved.username }, 88.dp)
        Column {
            TextButton(
                onClick = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                enabled = enabled,
            ) {
                Text(stringResource(if (state.changingPhoto) R.string.changing_photo else R.string.change_photo))
            }
            if (saved.avatarUrl != null) {
                TextButton(onClick = viewModel::removePhoto, enabled = enabled) {
                    Text(stringResource(R.string.remove_photo))
                }
            }
        }
    }
    if (state.unreadablePhoto) ErrorMessage(stringResource(R.string.avatar_unreadable))
}

@Composable
private fun Fields(state: EditProfileState, viewModel: EditProfileViewModel) {
    val form = state.form
    val enabled = !state.saving
    VyraTextField(
        value = form.displayName,
        onValueChange = { value -> viewModel.edit { it.copy(displayName = value) } },
        label = stringResource(R.string.name),
        error = state.fieldError("display_name"),
        enabled = enabled,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
    )
    VyraTextField(
        value = form.username,
        onValueChange = { value -> viewModel.edit { it.copy(username = value) } },
        label = stringResource(R.string.username),
        error = state.fieldError("username"),
        hint = stringResource(R.string.username_hint),
        enabled = enabled,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
    )
    val bioError = state.fieldError("bio")
    OutlinedTextField(
        value = form.bio,
        onValueChange = { value -> viewModel.edit { it.copy(bio = value) } },
        label = { Text(stringResource(R.string.bio)) },
        supportingText = { Text(bioError ?: "${form.bio.length}/150") },
        isError = bioError != null,
        enabled = enabled,
        maxLines = 4,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
    VyraTextField(
        value = form.website,
        onValueChange = { value -> viewModel.edit { it.copy(website = value) } },
        label = stringResource(R.string.website),
        error = state.fieldError("website"),
        enabled = enabled,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
    )
    VyraTextField(
        value = form.location,
        onValueChange = { value -> viewModel.edit { it.copy(location = value) } },
        label = stringResource(R.string.location),
        error = state.fieldError("location"),
        hint = stringResource(R.string.location_hint),
        enabled = enabled,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(form.isPrivate, enabled = enabled, role = Role.Switch) { value ->
                viewModel.edit { it.copy(isPrivate = value) }
            },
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
