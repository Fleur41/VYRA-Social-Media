package com.vyra.feature.create

import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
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
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.text
import com.vyra.core.ui.text

@Composable
fun NewReelScreen(onClose: () -> Unit, viewModel: NewReelViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val pick = rememberPicker(PickVisualMedia.VideoOnly, viewModel::onPicked)

    FormScreen(R.string.new_reel, state.isEmpty, state.sharing, state.shared, onClose) {
        state.uri?.let { VideoPreview(it, Modifier.align(Alignment.CenterHorizontally)) }
        if (state.usesSound) ChosenSound(state, viewModel::loadSound, viewModel::removeSound)
        PickButton(if (state.uri == null) R.string.choose_video else R.string.choose_another, !state.sharing, pick)
        if (state.uri != null) {
            state.problem?.let { ErrorMessage(it.text(LocalVideo.MAX_REEL_SECONDS)) }
            TextBox(state.caption, viewModel::onCaption, R.string.caption, !state.sharing)
            AuriCaptionHelp(state.caption, !state.sharing, viewModel::onCaption)
            Text(stringResource(R.string.audience), style = MaterialTheme.typography.titleMedium)
            AudienceChips(state.audience, !state.sharing, viewModel::onAudience)
            SwitchRow(R.string.allow_comments, state.allowComments, !state.sharing, viewModel::onAllowComments)
            SwitchRow(R.string.allow_downloads, state.allowDownloads, !state.sharing, viewModel::onAllowDownloads)
            // Someone else's sound is theirs to share; only the video's own can be offered.
            if (!state.usesSound) {
                SwitchRow(R.string.allow_sound_reuse, state.allowSoundReuse, !state.sharing, viewModel::onAllowSoundReuse)
            }
            Text(stringResource(R.string.reel_preparing), color = MaterialTheme.colorScheme.onSurfaceVariant)
            state.error?.let { FormError(it) }
            state.uploaded?.let { UploadProgress(it) }
            VyraButton(
                text = stringResource(R.string.share),
                onClick = viewModel::share,
                enabled = state.canShare || state.sharing,
                loading = state.sharing,
            )
        }
    }
}

/** The sound picked on a sound's page, which replaces the video's own. */
@Composable
private fun ChosenSound(state: NewReelState, onRetry: () -> Unit, onRemove: () -> Unit) {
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
        if (error != null) TextButton(onClick = onRetry, enabled = !state.sharing) { Text(stringResource(DesignR.string.retry)) }
        IconButton(onClick = onRemove, enabled = !state.sharing) {
            Icon(Icons.Filled.Close, stringResource(R.string.remove_sound))
        }
    }
}
