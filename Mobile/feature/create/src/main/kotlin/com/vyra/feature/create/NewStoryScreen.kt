package com.vyra.feature.create

import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.vyra.core.data.LocalVideo
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.ui.TapToPlayVideo
import com.vyra.core.ui.text

@Composable
fun NewStoryScreen(onClose: () -> Unit, viewModel: NewStoryViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isPrivate by viewModel.isPrivate.collectAsStateWithLifecycle()
    val pick = rememberPicker(PickVisualMedia.ImageAndVideo, viewModel::onPicked)

    FormScreen(R.string.new_story, state.uri == null, state.sharing, state.shared, onClose) {
        state.uri?.let { uri ->
            val preview = Modifier.align(Alignment.CenterHorizontally)
            if (state.isVideo) VideoPreview(uri, preview) else PhotoPreview(uri, state.altText, preview)
        }
        PickButton(
            if (state.uri == null) R.string.choose_photo_or_video else R.string.choose_another,
            !state.sharing,
            pick,
        )
        if (state.uri != null) {
            state.videoProblem?.let { ErrorMessage(it.text(LocalVideo.MAX_STORY_SECONDS)) }
            if (state.unreadablePhoto) ErrorMessage(stringResource(R.string.story_photo_unreadable))
            TextBox(state.caption, viewModel::onCaption, R.string.caption, !state.sharing)
            TextBox(
                state.altText,
                viewModel::onAltText,
                if (state.isVideo) R.string.alt_text_video else R.string.alt_text_label,
                !state.sharing,
                R.string.alt_text_hint,
            )
            Text(stringResource(R.string.audience), style = MaterialTheme.typography.titleMedium)
            Chips(
                options = listOf(false, true),
                selected = state.closeFriendsOnly,
                enabled = !state.sharing,
                label = { closeFriends ->
                    stringResource(
                        when {
                            closeFriends -> R.string.audience_close_friends
                            isPrivate -> R.string.audience_followers
                            else -> R.string.audience_public
                        },
                    )
                },
                onSelect = viewModel::onCloseFriendsOnly,
            )
            Text(stringResource(R.string.story_lasts), color = MaterialTheme.colorScheme.onSurfaceVariant)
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

@Composable
internal fun PickButton(label: Int, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = null, Modifier.padding(end = 8.dp))
        Text(stringResource(label))
    }
}

@Composable
private fun PhotoPreview(uri: String, altText: String, modifier: Modifier) {
    AsyncImage(
        model = uri,
        contentDescription = altText.ifBlank { null },
        contentScale = ContentScale.Fit,
        modifier = modifier.previewSize(),
    )
}

@Composable
internal fun VideoPreview(uri: String, modifier: Modifier = Modifier) =
    TapToPlayVideo(uri, posterUrl = null, description = null, modifier.previewSize())

/** The shape of a phone, so it looks the way others will see it. */
@Composable
private fun Modifier.previewSize() =
    height(320.dp).aspectRatio(9f / 16f).clip(MaterialTheme.shapes.medium).background(Color.Black)
