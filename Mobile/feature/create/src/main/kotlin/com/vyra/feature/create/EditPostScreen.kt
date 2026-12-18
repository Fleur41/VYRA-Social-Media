package com.vyra.feature.create

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.designsystem.RemoteImage
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.RetryRow

/** Changes a shared post: its photos or video stay, but their descriptions can change. Laid out like the screen it was made on. */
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
    val form = state.form
    val enabled = !state.saving

    if (tagging && form != null) {
        TagPeopleScreen(state.photos, form.tags, viewModel::tag, viewModel::untag, onDone = { tagging = false })
        return
    }
    FormScreen(
        title = R.string.edit_post_title,
        isEmpty = !state.hasChanges,
        sharing = state.saving,
        shared = state.done,
        onClose = onClose,
        spacing = 0.dp,
        bottomBar = {
            if (form != null) {
                ShareBar(state.canSave, state.saving, viewModel::save, label = R.string.edit_post_save) {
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
        val media = state.post?.media.orEmpty()
        if (media.isNotEmpty()) {
            LazyRow(contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(media, key = { it.id }) {
                    val altText = form.altTexts[it.id].orEmpty()
                    Box(Modifier.size(128.dp, 160.dp).clip(RoundedCornerShape(12.dp))) {
                        RemoteImage(it.imageUrl, altText.ifBlank { null }, Modifier.matchParentSize())
                        AltBadge(
                            described = altText.isNotBlank(),
                            isVideo = it.isVideo,
                            enabled = enabled,
                            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
                        ) { describing = it.id }
                    }
                }
            }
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
    state.post?.media?.find { it.id == describing }?.let { media ->
        AltTextSheet(
            image = media.imageUrl,
            isVideo = media.isVideo,
            altText = form.altTexts[media.id].orEmpty(),
            byAuri = media.id in state.byAuri,
            busy = state.describing == media.id,
            enabled = enabled && state.describing == null,
            error = state.error,
            onChange = { viewModel.onAltText(media.id, it) },
            // AURI looks at photos, not videos.
            onAskAuri = if (auriOn && !media.isVideo) ({ viewModel.describe(media.id) }) else null,
            onDismiss = { describing = null },
        )
    }
    when (sheet) {
        Sheet.LOCATION -> LocationSheet(form.location, viewModel::onLocation) { sheet = null }
        Sheet.AUDIENCE -> AudienceSheet(form.audience, { viewModel.onAudience(it); sheet = null }) { sheet = null }
        null -> Unit
    }
}
