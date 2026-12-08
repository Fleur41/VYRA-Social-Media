package com.vyra.feature.create

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.vyra.core.common.AppError
import com.vyra.core.data.Audience
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.text

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CreateScreen(onClose: () -> Unit, viewModel: CreateViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var discarding by rememberSaveable { mutableStateOf(false) }
    // The system's photo picker: the app only sees the photos chosen, so it needs no permission.
    val picker = rememberLauncherForActivityResult(PickMultipleVisualMedia(CreateViewModel.MAX_PHOTOS)) { uris ->
        viewModel.addPhotos(uris.map { it.toString() })
    }
    LaunchedEffect(state.shared) { if (state.shared) onClose() }
    val leave = { if (state.isEmpty) onClose() else discarding = true }
    BackHandler(enabled = !state.isEmpty && !state.shared, onBack = leave)

    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.new_post)) }, navigationIcon = { BackButton(leave) })
        },
    ) { padding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            OutlinedTextField(
                value = state.caption,
                onValueChange = viewModel::onCaption,
                placeholder = { Text(stringResource(R.string.caption_hint)) },
                enabled = !state.sharing,
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
            )
            state.photos.forEach { photo -> PhotoRow(photo, !state.sharing, viewModel) }
            if (state.photos.size < CreateViewModel.MAX_PHOTOS) {
                OutlinedButton(
                    onClick = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                    enabled = !state.sharing,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = null, Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.add_photos))
                }
            }
            Text(stringResource(R.string.audience), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Audience.entries.forEach { audience ->
                    FilterChip(
                        selected = state.audience == audience,
                        onClick = { viewModel.onAudience(audience) },
                        enabled = !state.sharing,
                        label = { Text(stringResource(audience.label)) },
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(
                        state.allowComments,
                        enabled = !state.sharing,
                        role = Role.Switch,
                        onValueChange = viewModel::onAllowComments,
                    ),
            ) {
                Text(stringResource(R.string.allow_comments), Modifier.weight(1f))
                Switch(state.allowComments, onCheckedChange = null)
            }
            if (state.unreadablePhoto) ErrorMessage(stringResource(R.string.photo_unreadable))
            state.error?.let { error ->
                ErrorMessage((error as? AppError.Api)?.fields?.values?.firstOrNull() ?: error.text())
            }
            state.uploading?.let { Text(stringResource(R.string.uploading, it, state.photos.size)) }
            VyraButton(
                text = stringResource(R.string.share),
                onClick = viewModel::share,
                enabled = state.canShare || state.sharing,
                loading = state.sharing,
            )
        }
    }
    if (discarding) {
        AlertDialog(
            onDismissRequest = { discarding = false },
            title = { Text(stringResource(R.string.discard_question)) },
            text = { Text(stringResource(R.string.discard_body)) },
            confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.discard)) } },
            dismissButton = {
                TextButton(onClick = { discarding = false }) { Text(stringResource(R.string.keep_editing)) }
            },
        )
    }
}

@Composable
private fun PhotoRow(photo: Photo, enabled: Boolean, viewModel: CreateViewModel) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(
            model = photo.uri,
            contentDescription = photo.altText.ifBlank { null },
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(88.dp).clip(MaterialTheme.shapes.small),
        )
        OutlinedTextField(
            value = photo.altText,
            onValueChange = { viewModel.onAltText(photo.uri, it) },
            label = { Text(stringResource(R.string.alt_text_label)) },
            supportingText = { Text(stringResource(R.string.alt_text_hint)) },
            enabled = enabled,
            maxLines = 3,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { viewModel.removePhoto(photo.uri) }, enabled = enabled) {
            Icon(Icons.Filled.Close, stringResource(R.string.remove_photo))
        }
    }
}

private val Audience.label
    get() = when (this) {
        Audience.PUBLIC -> R.string.audience_public
        Audience.FOLLOWERS -> R.string.audience_followers
        Audience.CLOSE_FRIENDS -> R.string.audience_close_friends
    }
