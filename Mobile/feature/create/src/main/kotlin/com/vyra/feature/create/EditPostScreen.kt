package com.vyra.feature.create

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.RetryRow

/** Changes a shared post: the photos of a post too, while a reel keeps its video. Laid out like the screen it was made on. */
@Composable
fun EditPostScreen(
    onClose: () -> Unit,
    viewModel: EditPostViewModel = hiltViewModel(),
    auri: AuriHelpViewModel = hiltViewModel(),
) {
    val auriOn = auri.state.collectAsStateWithLifecycle().value.available
    // The photo or video whose description is open.
    var describing by rememberSaveable { mutableStateOf<String?>(null) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tagging by rememberSaveable { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf<Sheet?>(null) }
    var capturing by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val hasCamera = remember { context.hasCamera }
    // The system's photo picker: the app only sees the photos chosen, so it needs no permission.
    val picker = rememberLauncherForActivityResult(PickMultipleVisualMedia(CreateViewModel.MAX_PHOTOS)) { uris ->
        viewModel.addPhotos(uris.map { it.toString() })
    }
    val form = state.form
    val enabled = !state.saving

    if (tagging && form != null) {
        TagPeopleScreen(state.photos, form.tags, viewModel::tag, viewModel::untag, onDone = { tagging = false })
        return
    }
    if (capturing) {
        CameraScreen(
            kind = CaptureKind.PHOTO,
            maxSeconds = 0,
            onCaptured = {
                viewModel.addPhotos(listOf(it))
                capturing = false
            },
            onClose = { capturing = false },
        )
        return
    }
    FormScreen(
        title = R.string.edit_post_title,
        hasChanges = state.hasChanges,
        done = state.done,
        onClose = onClose,
        spacing = 0.dp,
        bottomBar = {
            if (form != null) {
                ShareBar(state.canSave, state.saving, viewModel::save, label = R.string.edit_post_save) {
                    if (state.unreadable) ErrorMessage(stringResource(R.string.photo_unreadable))
                    state.error?.let { FormError(it) }
                }
            }
        },
    ) {
        val error = state.error
        if (form == null) {
            if (error != null) RetryRow(error, viewModel::load) else LoadingRow()
            return@FormScreen
        }
        val changeable = state.canChangeMedia
        if (changeable || form.media.isNotEmpty()) {
            MediaStrip(
                items = form.media.map { StripItem(it.key, it.image, form.altTexts[it.key].orEmpty(), it.isVideo) },
                enabled = enabled,
                canAdd = changeable && form.media.size < CreateViewModel.MAX_PHOTOS,
                onAdd = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                onCamera = if (hasCamera) ({ capturing = true }) else null,
                onRemove = if (changeable) viewModel::removeMedia else null,
                onMove = if (changeable) viewModel::moveMedia else null,
                onDescribe = { describing = it },
            )
            if (state.removesMedia) StripNote(R.string.edit_post_removed_note)
        }
        TextField(
            value = form.caption,
            onValueChange = viewModel::onCaption,
            placeholder = { Text(stringResource(R.string.add_caption)) },
            enabled = enabled,
            colors = plainField(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp).padding(horizontal = 4.dp),
        )
        HorizontalDivider()
        PostOptionRows(
            tags = form.tags,
            location = form.location,
            audience = form.audience,
            enabled = enabled,
            onTags = { tagging = true },
            onLocation = { sheet = Sheet.LOCATION },
            onAudience = { sheet = Sheet.AUDIENCE },
        )
        HorizontalDivider()
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            SwitchRow(R.string.allow_comments, form.allowComments, enabled, viewModel::onAllowComments)
            SwitchRow(R.string.allow_downloads, form.allowDownloads, enabled, viewModel::onAllowDownloads)
        }
        Spacer(Modifier.size(16.dp))
    }
    if (form == null) return
    form.media.find { it.key == describing }?.let { media ->
        AltTextSheet(
            image = media.image,
            isVideo = media.isVideo,
            altText = form.altTexts[media.key].orEmpty(),
            byAuri = media.key in state.byAuri,
            busy = state.describing == media.key,
            enabled = enabled && state.describing == null,
            error = state.error,
            onChange = { viewModel.onAltText(media.key, it) },
            // AURI looks at photos, not videos.
            onAskAuri = if (auriOn && !media.isVideo) ({ viewModel.describe(media.key) }) else null,
            onDismiss = { describing = null },
        )
    }
    when (sheet) {
        Sheet.LOCATION -> LocationSheet(form.location, viewModel::onLocation) { sheet = null }
        Sheet.AUDIENCE -> AudienceSheet(form.audience, { viewModel.onAudience(it); sheet = null }) { sheet = null }
        null -> Unit
    }
}
