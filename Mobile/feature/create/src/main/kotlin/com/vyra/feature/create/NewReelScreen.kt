package com.vyra.feature.create

import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextField
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.vyra.core.ui.TapToPlayVideo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.data.LocalVideo
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.R as DesignR
import com.vyra.core.designsystem.text
import com.vyra.core.ui.text

/**
 * A new reel, laid out like New post: the video big at the top, a plain caption, a row for who can see it and the
 * switches under "Advanced settings", with Share kept at the bottom.
 */
@Composable
fun NewReelScreen(onClose: () -> Unit, viewModel: NewReelViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val media = rememberMediaSource(PickVisualMedia.VideoOnly, viewModel.isDraft, viewModel::onPicked)
    val enabled = state.keeping == Keeping.NO
    var tagging by rememberSaveable { mutableStateOf(false) }
    var choosingAudience by rememberSaveable { mutableStateOf(false) }

    if (tagging) {
        // A video has no still place to put a name, so people are tagged in the whole reel.
        TagPeopleScreen(photos = emptyList(), state.tags, viewModel::tag, viewModel::untag, onDone = { tagging = false })
        return
    }
    if (media.capturing) {
        CameraScreen(
            kind = CaptureKind.VIDEO,
            maxSeconds = LocalVideo.MAX_REEL_SECONDS,
            onCaptured = {
                viewModel.onPicked(it)
                media.close()
            },
            onClose = { if (state.isEmpty) onClose() else media.close() },
            onGallery = media.gallery,
        )
        return
    }
    FormScreen(
        title = R.string.new_reel,
        hasChanges = state.hasChanges,
        done = state.keeping == Keeping.DONE,
        onClose = onClose,
        drafts = DraftChoice(viewModel.isDraft, busy = !enabled, canSave = state.canSaveDraft, viewModel::saveDraft),
        spacing = 0.dp,
        bottomBar = {
            ShareBar(state.canShare, state.keeping == Keeping.TO_SHARE, viewModel::share) {
                // Beside the button that was pressed: the end of the form may be off screen.
                if (state.noRoom) ErrorMessage(stringResource(R.string.creation_no_room))
            }
        },
    ) {
        ReelPreview(state.uri, enabled, media.open, Modifier.align(Alignment.CenterHorizontally).padding(16.dp))
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.usesSound) ChosenSound(state, viewModel::loadSound, viewModel::removeSound)
            state.problem?.let { ErrorMessage(it.text(LocalVideo.MAX_REEL_SECONDS)) }
        }
        TextField(
            value = state.caption,
            onValueChange = viewModel::onCaption,
            placeholder = { Text(stringResource(R.string.add_caption)) },
            enabled = enabled,
            colors = plainField(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp).padding(horizontal = 4.dp),
        )
        Box(Modifier.padding(horizontal = 16.dp)) { AuriCaptionHelp(state.caption, enabled, viewModel::onCaption) }
        HorizontalDivider(Modifier.padding(top = 12.dp))
        TagRow(state.tags, enabled) { tagging = true }
        OptionRow(
            icon = state.audience.icon,
            label = stringResource(R.string.audience),
            value = stringResource(state.audience.label),
            enabled = enabled,
            onClick = { choosingAudience = true },
        )
        HorizontalDivider()
        Text(
            stringResource(R.string.advanced_settings),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
        )
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SwitchRow(R.string.allow_comments, state.allowComments, enabled, viewModel::onAllowComments)
            SwitchRow(R.string.allow_downloads, state.allowDownloads, enabled, viewModel::onAllowDownloads)
            // Someone else's sound is theirs to share; only the video's own can be offered.
            if (!state.usesSound) {
                SwitchRow(R.string.allow_sound_reuse, state.allowSoundReuse, enabled, viewModel::onAllowSoundReuse)
            }
            Text(
                stringResource(R.string.reel_preparing),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.size(16.dp))
    }

    if (choosingAudience) {
        AudienceSheet(state.audience, { viewModel.onAudience(it); choosingAudience = false }) { choosingAudience = false }
    }
}

/** The video in a phone's shape, as others will see it, or a tile to choose one. */
@Composable
private fun ReelPreview(uri: String?, enabled: Boolean, onPick: () -> Unit, modifier: Modifier) {
    val shape = Modifier.height(360.dp).aspectRatio(9f / 16f).clip(RoundedCornerShape(12.dp))
    if (uri == null) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            modifier = modifier
                .then(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(enabled = enabled, role = Role.Button, onClick = onPick),
        ) {
            Icon(Icons.Outlined.VideoLibrary, contentDescription = null, Modifier.size(32.dp))
            Text(stringResource(R.string.choose_video), style = MaterialTheme.typography.labelLarge)
        }
        return
    }
    Box(modifier.then(shape)) {
        TapToPlayVideo(uri, posterUrl = null, description = null, Modifier.matchParentSize())
        IconButton(onClick = onPick, enabled = enabled, modifier = Modifier.align(Alignment.TopEnd)) {
            Box(Modifier.size(32.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape), Alignment.Center) {
                Icon(Icons.Outlined.VideoLibrary, stringResource(R.string.choose_another), Modifier.size(18.dp), tint = Color.White)
            }
        }
    }
}

/** The sound picked on a sound's page, which replaces the video's own. */
@Composable
private fun ChosenSound(state: NewReelState, onRetry: () -> Unit, onRemove: () -> Unit) {
    val enabled = state.keeping == Keeping.NO
    val sound = state.sound
    val error = state.soundError
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium)
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Icon(Icons.Outlined.MusicNote, contentDescription = null)
        Column(Modifier.weight(1f)) {
            when {
                sound != null -> {
                    Text(sound.title, style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(R.string.sound_replaces_own),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                error != null -> {
                    Text(stringResource(R.string.sound_failed), style = MaterialTheme.typography.titleSmall)
                    Text(error.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                else -> Text(stringResource(R.string.sound_loading), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (error != null) TextButton(onClick = onRetry, enabled = enabled) { Text(stringResource(DesignR.string.retry)) }
        IconButton(onClick = onRemove, enabled = enabled) {
            Icon(Icons.Filled.Close, stringResource(R.string.remove_sound))
        }
    }
}
