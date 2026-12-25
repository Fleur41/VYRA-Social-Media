package com.vyra.feature.create

import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.vyra.core.data.LocalVideo
import com.vyra.core.data.VideoProblem
import com.vyra.core.designsystem.Avatar
import com.vyra.core.ui.LightStatusIcons
import com.vyra.core.ui.TapToPlayVideo
import com.vyra.core.ui.text

private val CLOSE_FRIENDS_GREEN = Color(0xFF4CD97B)
private val PILL = Color(0xFF262626)

/**
 * A new story, the way Instagram shows it: the photo or video fills the screen with the caption on top of it, and two
 * buttons at the bottom share it to everyone who sees the account's stories or to close friends only.
 */
@Composable
fun NewStoryScreen(onClose: () -> Unit, viewModel: NewStoryViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val me by viewModel.me.collectAsStateWithLifecycle()
    val media = rememberMediaSource(PickVisualMedia.ImageAndVideo, viewModel.isDraft, viewModel::onPicked)
    var discarding by rememberSaveable { mutableStateOf(false) }
    var describing by rememberSaveable { mutableStateOf(false) }
    val isEmpty = state.uri == null
    val done = state.keeping == Keeping.DONE
    val busy = !state.isEditable
    val leave = {
        when {
            // It's being kept, and closes by itself in a moment.
            busy -> Unit
            state.hasChanges -> discarding = true
            else -> onClose()
        }
    }
    LaunchedEffect(done) { if (done) onClose() }
    if (media.capturing) {
        CameraScreen(
            kind = CaptureKind.BOTH,
            maxSeconds = LocalVideo.MAX_STORY_SECONDS,
            onCaptured = {
                viewModel.onPicked(it)
                media.close()
            },
            onClose = { if (isEmpty) onClose() else media.close() },
            onGallery = media.gallery,
        )
        return
    }
    LightStatusIcons()
    BackHandler(enabled = (state.hasChanges || busy) && !done, onBack = leave)

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .systemBarsPadding()
            .imePadding(),
    ) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(16.dp)).background(PILL)) {
            val uri = state.uri
            when {
                uri == null -> EmptyStory(media.open, Modifier.align(Alignment.Center))
                state.isVideo -> TapToPlayVideo(uri, posterUrl = null, description = null, Modifier.fillMaxSize(), playAtOnce = true)
                else -> AsyncImage(
                    model = uri,
                    contentDescription = state.altText.ifBlank { null },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            TopControls(state, leave, media.open, onDescribe = { describing = true })
            if (!isEmpty) CaptionOverlay(state.caption, state.isEditable, viewModel::onCaption, Modifier.align(Alignment.BottomCenter))
        }
        Messages(state)
        if (!isEmpty) ShareButtons(state, me?.avatarUrl, me?.displayName.orEmpty().ifBlank { me?.username.orEmpty() }, me?.isPrivate == true, viewModel::share)
    }

    if (discarding) {
        val drafts = DraftChoice(viewModel.isDraft, busy, canSave = state.canShare, viewModel::saveDraft)
        LeaveDialog(drafts, onDiscard = onClose, onKeep = { discarding = false })
    }
    if (describing && !isEmpty) DescribeSheet(state, viewModel::onAltText) { describing = false }
}

@Composable
private fun EmptyStory(onPick: () -> Unit, modifier: Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onPick).padding(24.dp),
    ) {
        Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
        Text(stringResource(R.string.choose_photo_or_video), color = Color.White, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.story_lasts), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun TopControls(state: NewStoryState, onClose: () -> Unit, onPick: () -> Unit, onDescribe: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(4.dp)) {
        RoundButton(onClose, enabled = state.isEditable) {
            Icon(Icons.Filled.Close, stringResource(R.string.close), tint = Color.White)
        }
        Box(Modifier.weight(1f))
        if (state.uri != null) {
            val described = state.altText.isNotBlank()
            val label = stringResource(if (state.isVideo) R.string.alt_text_video else R.string.alt_text_label)
            Text(
                stringResource(R.string.alt_badge),
                color = if (described) Color.Black else Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (described) Color.White else Color.Black.copy(alpha = 0.5f))
                    .clickable(enabled = state.isEditable, role = Role.Button, onClick = onDescribe)
                    .semantics { contentDescription = label }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
            RoundButton(onPick, enabled = state.isEditable) {
                Icon(Icons.Outlined.AddPhotoAlternate, stringResource(R.string.choose_another), tint = Color.White)
            }
        }
    }
}

@Composable
private fun RoundButton(onClick: () -> Unit, enabled: Boolean, icon: @Composable () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Box(Modifier.size(36.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape), Alignment.Center) { icon() }
    }
}

/** The caption sits on the picture, over a shade so white text reads on light photos too. */
@Composable
private fun CaptionOverlay(caption: String, enabled: Boolean, onCaption: (String) -> Unit, modifier: Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
            .padding(top = 32.dp, bottom = 8.dp),
    ) {
        TextField(
            value = caption,
            onValueChange = onCaption,
            enabled = enabled,
            placeholder = {
                Text(stringResource(R.string.add_caption), Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            },
            textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center, fontWeight = FontWeight.Medium),
            maxLines = 4,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                disabledContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                disabledTextColor = Color.White,
                cursorColor = Color.White,
                focusedPlaceholderColor = Color.White.copy(alpha = 0.7f),
                unfocusedPlaceholderColor = Color.White.copy(alpha = 0.7f),
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Messages(state: NewStoryState) {
    val message = when {
        state.videoProblem != null -> state.videoProblem.text(LocalVideo.MAX_STORY_SECONDS)
        state.problem == KeepProblem.NO_ROOM -> stringResource(R.string.creation_no_room)
        state.problem != null && state.isVideo -> VideoProblem.UNREADABLE.text(LocalVideo.MAX_STORY_SECONDS)
        state.problem != null -> stringResource(R.string.story_photo_unreadable)
        else -> return
    }
    Text(
        message,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    )
}

@Composable
private fun ShareButtons(
    state: NewStoryState,
    avatarUrl: String?,
    /** For the avatar's letter when there's no photo. */
    name: String,
    isPrivate: Boolean,
    onShare: (closeFriendsOnly: Boolean) -> Unit,
) {
    val enabled = state.canShare
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        val everyone = stringResource(if (isPrivate) R.string.audience_followers else R.string.audience_public)
        SharePill(
            label = stringResource(R.string.your_story),
            description = stringResource(R.string.share_story_to, everyone),
            enabled = enabled,
            loading = state.keeping == Keeping.TO_SHARE && !state.closeFriendsOnly,
            onClick = { onShare(false) },
        ) { Avatar(avatarUrl, name, 24.dp) }
        SharePill(
            label = stringResource(R.string.audience_close_friends),
            description = stringResource(R.string.share_story_to, stringResource(R.string.audience_close_friends)),
            enabled = enabled,
            loading = state.keeping == Keeping.TO_SHARE && state.closeFriendsOnly,
            onClick = { onShare(true) },
        ) {
            Box(Modifier.size(24.dp).background(CLOSE_FRIENDS_GREEN, CircleShape), Alignment.Center) {
                Icon(Icons.Filled.Star, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun RowScope.SharePill(
    label: String,
    description: String,
    enabled: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        modifier = Modifier
            .weight(1f)
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(PILL)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = 12.dp),
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp) else leading()
        Text(
            label,
            color = if (enabled || loading) Color.White else Color.White.copy(alpha = 0.5f),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DescribeSheet(state: NewStoryState, onChange: (String) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(if (state.isVideo) R.string.alt_text_video else R.string.alt_text_label),
                style = MaterialTheme.typography.titleMedium,
            )
            OutlinedTextField(
                value = state.altText,
                onValueChange = onChange,
                supportingText = { Text(stringResource(R.string.alt_text_hint)) },
                enabled = state.isEditable,
                minLines = 3,
                maxLines = 6,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) }
            }
        }
    }
}
