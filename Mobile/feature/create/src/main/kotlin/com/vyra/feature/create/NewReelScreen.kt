package com.vyra.feature.create

import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.data.LocalVideo
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.ui.text

@Composable
fun NewReelScreen(onClose: () -> Unit, viewModel: NewReelViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val pick = rememberPicker(PickVisualMedia.VideoOnly, viewModel::onPicked)

    FormScreen(R.string.new_reel, state.isEmpty, state.sharing, state.shared, onClose) {
        state.uri?.let { VideoPreview(it, Modifier.align(Alignment.CenterHorizontally)) }
        PickButton(if (state.uri == null) R.string.choose_video else R.string.choose_another, !state.sharing, pick)
        if (state.uri != null) {
            state.problem?.let { ErrorMessage(it.text(LocalVideo.MAX_REEL_SECONDS)) }
            TextBox(state.caption, viewModel::onCaption, R.string.caption, !state.sharing)
            Text(stringResource(R.string.audience), style = MaterialTheme.typography.titleMedium)
            AudienceChips(state.audience, !state.sharing, viewModel::onAudience)
            SwitchRow(R.string.allow_comments, state.allowComments, !state.sharing, viewModel::onAllowComments)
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
