package com.vyra.feature.create

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.VyraButton

@Composable
fun CreateScreen(
    onClose: () -> Unit,
    viewModel: CreateViewModel = hiltViewModel(),
    auri: AuriHelpViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val auriOn = auri.state.collectAsStateWithLifecycle().value.available
    // The system's photo picker: the app only sees the photos chosen, so it needs no permission.
    val picker = rememberLauncherForActivityResult(PickMultipleVisualMedia(CreateViewModel.MAX_PHOTOS)) { uris ->
        viewModel.addPhotos(uris.map { it.toString() })
    }

    FormScreen(R.string.new_post, state.isEmpty, state.sharing, state.shared, onClose) {
        OutlinedTextField(
            value = state.caption,
            onValueChange = viewModel::onCaption,
            placeholder = { Text(stringResource(R.string.caption_hint)) },
            enabled = !state.sharing,
            shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
        )
        AuriCaptionHelp(state.caption, !state.sharing, viewModel::onCaption, auri)
        state.photos.forEach { photo -> PhotoRow(photo, state.describing, !state.sharing, auriOn, viewModel) }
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
        AudienceChips(state.audience, !state.sharing, viewModel::onAudience)
        SwitchRow(R.string.allow_comments, state.allowComments, !state.sharing, viewModel::onAllowComments)
        if (state.unreadablePhoto) ErrorMessage(stringResource(R.string.photo_unreadable))
        state.error?.let { FormError(it) }
        state.uploading?.let { Text(stringResource(R.string.uploading, it, state.photos.size)) }
        VyraButton(
            text = stringResource(R.string.share),
            onClick = viewModel::share,
            enabled = state.canShare || state.sharing,
            loading = state.sharing,
        )
    }
}

@Composable
private fun PhotoRow(photo: Photo, describing: String?, enabled: Boolean, auriOn: Boolean, viewModel: CreateViewModel) {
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
            supportingText = { Text(stringResource(if (photo.byAuri) R.string.alt_text_by_auri else R.string.alt_text_hint)) },
            trailingIcon = if (!auriOn) {
                null
            } else {
                {
                    if (describing == photo.uri) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    } else {
                        IconButton(onClick = { viewModel.describe(photo.uri) }, enabled = enabled && describing == null) {
                            Icon(Icons.Outlined.AutoAwesome, stringResource(R.string.alt_text_ask_auri), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            },
            enabled = enabled && describing != photo.uri,
            maxLines = 3,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { viewModel.removePhoto(photo.uri) }, enabled = enabled) {
            Icon(Icons.Filled.Close, stringResource(R.string.remove_photo))
        }
    }
}
