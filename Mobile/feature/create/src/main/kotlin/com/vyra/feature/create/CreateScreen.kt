package com.vyra.feature.create

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.vyra.core.common.AppError
import com.vyra.core.data.Audience
import com.vyra.core.designsystem.ErrorMessage

/**
 * A new photo post, laid out like Instagram's last step: the photos big at the top, a plain caption, then a row for
 * each choice. The picker opens by itself the first time, as there's nothing to post without a photo.
 */
@Composable
fun CreateScreen(
    onClose: () -> Unit,
    viewModel: CreateViewModel = hiltViewModel(),
    auri: AuriHelpViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val auriOn = auri.state.collectAsStateWithLifecycle().value.available
    val enabled = state.keeping == Keeping.NO
    // The system's photo picker: the app only sees the photos chosen, so it needs no permission.
    val picker = rememberLauncherForActivityResult(PickMultipleVisualMedia(CreateViewModel.MAX_PHOTOS)) { uris ->
        viewModel.addPhotos(uris.map { it.toString() })
    }
    val pick = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
    var opened by rememberSaveable { mutableStateOf(viewModel.isDraft) }
    LaunchedEffect(Unit) {
        if (!opened) {
            opened = true
            pick()
        }
    }
    var describing by rememberSaveable { mutableStateOf<String?>(null) }
    var sheet by rememberSaveable { mutableStateOf<Sheet?>(null) }
    var capturing by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val hasCamera = remember { context.hasCamera }
    var tagging by rememberSaveable { mutableStateOf(false) }

    if (tagging) {
        TagPeopleScreen(state.photos, state.tags, viewModel::tag, viewModel::untag, onDone = { tagging = false })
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
        title = R.string.new_post,
        hasChanges = state.hasChanges,
        done = state.keeping == Keeping.DONE,
        onClose = onClose,
        drafts = DraftChoice(viewModel.isDraft, busy = !enabled, canSave = state.describing == null, viewModel::saveDraft),
        spacing = 0.dp,
        bottomBar = {
            ShareBar(state.canShare, state.keeping == Keeping.TO_SHARE, viewModel::share) {
                // Beside the button that was pressed: the end of the form may be off screen.
                state.problem?.let {
                    ErrorMessage(stringResource(if (it == KeepProblem.NO_ROOM) R.string.creation_no_room else R.string.photo_unreadable))
                }
                state.error?.let { FormError(it) }
            }
        },
    ) {
        MediaStrip(
            photos = state.photos,
            enabled = enabled,
            canAdd = state.photos.size < CreateViewModel.MAX_PHOTOS,
            onAdd = pick,
            onCamera = if (hasCamera) ({ capturing = true }) else null,
            onRemove = viewModel::removePhoto,
            onDescribe = { describing = it },
        )
        TextField(
            value = state.caption,
            onValueChange = viewModel::onCaption,
            placeholder = { Text(stringResource(R.string.add_caption)) },
            enabled = enabled,
            colors = plainField(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp).padding(horizontal = 4.dp),
        )
        Box(Modifier.padding(horizontal = 16.dp)) { AuriCaptionHelp(state.caption, enabled, viewModel::onCaption, auri) }
        HorizontalDivider(Modifier.padding(top = 12.dp))
        PostOptionRows(
            tags = state.tags,
            location = state.location,
            audience = state.audience,
            enabled = enabled,
            onTags = { tagging = true },
            onLocation = { sheet = Sheet.LOCATION },
            onAudience = { sheet = Sheet.AUDIENCE },
        )
        HorizontalDivider()
        Text(
            stringResource(R.string.advanced_settings),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
        )
        Column(Modifier.padding(horizontal = 16.dp)) {
            SwitchRow(R.string.allow_comments, state.allowComments, enabled, viewModel::onAllowComments)
            SwitchRow(R.string.allow_downloads, state.allowDownloads, enabled, viewModel::onAllowDownloads)
        }
        Spacer(Modifier.size(16.dp))
    }

    when (sheet) {
        Sheet.LOCATION -> LocationSheet(state.location, viewModel::onLocation) { sheet = null }
        Sheet.AUDIENCE -> AudienceSheet(state.audience, { viewModel.onAudience(it); sheet = null }) { sheet = null }
        null -> Unit
    }
    state.photos.firstOrNull { it.uri == describing }?.let { photo ->
        AltTextSheet(
            image = photo.uri,
            isVideo = false,
            altText = photo.altText,
            byAuri = photo.byAuri,
            busy = state.describing == photo.uri,
            enabled = enabled && state.describing == null,
            error = state.error,
            onChange = { viewModel.onAltText(photo.uri, it) },
            onAskAuri = if (auriOn) ({ viewModel.describe(photo.uri) }) else null,
            onDismiss = { describing = null },
        )
    }
}

internal enum class Sheet { LOCATION, AUDIENCE }

private val TILE_WIDTH = 224.dp
private val TILE_HEIGHT = 280.dp // 4:5, the shape most posts are shown in

@Composable
private fun MediaStrip(
    photos: List<Photo>,
    enabled: Boolean,
    canAdd: Boolean,
    onAdd: () -> Unit,
    /** `null` on phones without a camera. */
    onCamera: (() -> Unit)?,
    onRemove: (String) -> Unit,
    onDescribe: (String) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(photos, key = { it.uri }) { photo -> PhotoTile(photo, enabled, onRemove, onDescribe) }
        if (canAdd) {
            item(key = "add") {
                AddTile(Icons.Outlined.AddPhotoAlternate, R.string.add_photos, if (photos.isEmpty()) TILE_WIDTH else TILE_WIDTH / 2, enabled, onAdd)
            }
            if (onCamera != null) {
                item(key = "camera") { AddTile(Icons.Outlined.PhotoCamera, R.string.camera_take_photo, TILE_WIDTH / 2, enabled, onCamera) }
            }
        }
    }
}

@Composable
private fun AddTile(icon: ImageVector, @StringRes label: Int, width: Dp, enabled: Boolean, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        modifier = Modifier
            .size(width, TILE_HEIGHT)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    ) {
        Icon(icon, contentDescription = null, Modifier.size(32.dp))
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

@Composable
private fun PhotoTile(photo: Photo, enabled: Boolean, onRemove: (String) -> Unit, onDescribe: (String) -> Unit) {
    Box(Modifier.size(TILE_WIDTH, TILE_HEIGHT).clip(RoundedCornerShape(12.dp))) {
        AsyncImage(
            model = photo.uri,
            contentDescription = photo.altText.ifBlank { null },
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
        )
        IconButton(onClick = { onRemove(photo.uri) }, enabled = enabled, modifier = Modifier.align(Alignment.TopEnd)) {
            Box(Modifier.size(28.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape), Alignment.Center) {
                Icon(Icons.Filled.Close, stringResource(R.string.remove_photo), Modifier.size(18.dp), tint = Color.White)
            }
        }
        AltBadge(
            described = photo.altText.isNotBlank(),
            isVideo = false,
            enabled = enabled,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
        ) { onDescribe(photo.uri) }
    }
}

/** Instagram's "ALT" badge: filled once the photo or video has a description. */
@Composable
internal fun AltBadge(described: Boolean, isVideo: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val badge = stringResource(
        when {
            isVideo -> if (described) R.string.alt_text_video_edit else R.string.alt_text_video
            else -> if (described) R.string.alt_text_edit else R.string.alt_text_label
        },
    )
    Text(
        stringResource(R.string.alt_badge),
        color = if (described) Color.Black else Color.White,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (described) Color.White else Color.Black.copy(alpha = 0.6f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = badge }
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

/** The people, place and audience of a post, the same when making and when editing one. */
@Composable
internal fun PostOptionRows(
    tags: List<TaggedPerson>,
    location: String,
    audience: Audience,
    enabled: Boolean,
    onTags: () -> Unit,
    onLocation: () -> Unit,
    onAudience: () -> Unit,
) {
    TagRow(tags, enabled, onTags)
    OptionRow(
        icon = Icons.Outlined.LocationOn,
        label = location.ifBlank { stringResource(R.string.add_location) },
        value = null,
        enabled = enabled,
        onClick = onLocation,
    )
    OptionRow(
        icon = audience.icon,
        label = stringResource(R.string.audience),
        value = stringResource(audience.label),
        enabled = enabled,
        onClick = onAudience,
    )
}

@Composable
internal fun TagRow(tags: List<TaggedPerson>, enabled: Boolean, onClick: () -> Unit) {
    OptionRow(
        icon = Icons.Outlined.PersonOutline,
        label = stringResource(R.string.tag_people),
        value = when (tags.size) {
            0 -> null
            1 -> tags.first().user.username
            else -> pluralStringResource(R.plurals.tag_people_count, tags.size, tags.size)
        },
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
internal fun OptionRow(icon: ImageVector, label: String, value: String?, enabled: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
    ) {
        Icon(icon, contentDescription = null)
        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        value?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LocationSheet(current: String, onChange: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(current) }
    val save = {
        onChange(text.trim())
        onDismiss()
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.add_location), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(CreateViewModel.MAX_LOCATION) },
                placeholder = { Text(stringResource(R.string.post_location_hint)) },
                supportingText = { Text(stringResource(R.string.location_note)) },
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.LocationOn, contentDescription = null) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (current.isNotBlank()) {
                    TextButton(onClick = {
                        onChange("")
                        onDismiss()
                    }) { Text(stringResource(R.string.remove_location)) }
                }
                TextButton(onClick = save) { Text(stringResource(R.string.done)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AudienceSheet(selected: Audience, onSelect: (Audience) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text(
                stringResource(R.string.audience),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Audience.entries.forEach { audience ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .selectable(audience == selected, role = Role.RadioButton) { onSelect(audience) }
                        .padding(horizontal = 16.dp),
                ) {
                    Icon(audience.icon, contentDescription = null)
                    Text(stringResource(audience.label), Modifier.weight(1f))
                    RadioButton(selected = audience == selected, onClick = null)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AltTextSheet(
    image: String?,
    isVideo: Boolean,
    altText: String,
    byAuri: Boolean,
    /** AURI is writing. */
    busy: Boolean,
    enabled: Boolean,
    error: AppError?,
    onChange: (String) -> Unit,
    /** `null` when AURI can't help here. */
    onAskAuri: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    // Only what went wrong in here: an error from sharing shows beside its own button.
    var asked by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)),
                )
                Column(Modifier.weight(1f)) {
                    Text(stringResource(if (isVideo) R.string.alt_text_video else R.string.alt_text_label), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.alt_text_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            OutlinedTextField(
                value = altText,
                onValueChange = onChange,
                supportingText = if (byAuri) ({ Text(stringResource(R.string.alt_text_by_auri)) }) else null,
                enabled = enabled && !busy,
                minLines = 3,
                maxLines = 6,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
            if (asked && !busy) error?.let { FormError(it) }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                if (onAskAuri != null) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.padding(start = 12.dp).size(24.dp), strokeWidth = 2.dp)
                    } else {
                        TextButton(
                            onClick = {
                                asked = true
                                onAskAuri()
                            },
                            enabled = enabled,
                        ) {
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.alt_text_ask_auri))
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) }
            }
        }
    }
}

@Composable
internal fun plainField() = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    disabledContainerColor = Color.Transparent,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
)

internal val Audience.icon
    get() = when (this) {
        Audience.PUBLIC -> Icons.Outlined.Public
        Audience.FOLLOWERS -> Icons.Outlined.Group
        Audience.CLOSE_FRIENDS -> Icons.Outlined.StarBorder
    }

@get:StringRes
internal val Audience.label
    get() = when (this) {
        Audience.PUBLIC -> R.string.audience_public
        Audience.FOLLOWERS -> R.string.audience_followers
        Audience.CLOSE_FRIENDS -> R.string.audience_close_friends
    }
