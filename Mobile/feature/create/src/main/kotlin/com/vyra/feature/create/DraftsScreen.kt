package com.vyra.feature.create

import android.content.Context
import android.media.MediaMetadataRetriever
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.vyra.core.data.Creation
import com.vyra.core.data.CreationKind
import com.vyra.core.data.Outbox
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.ui.timeAgo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data object DraftsRoute

@HiltViewModel
class DraftsViewModel @Inject constructor(private val outbox: Outbox) : ViewModel() {
    /** `null` while they load. */
    val drafts: StateFlow<List<Creation>?> = outbox.drafts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun delete(id: String) {
        viewModelScope.launch { outbox.delete(id) }
    }
}

/** What was started and kept for later, last saved first. Tapping one opens it to finish. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DraftsScreen(onBack: () -> Unit, onOpen: (Creation) -> Unit, viewModel: DraftsViewModel = hiltViewModel()) {
    val drafts by viewModel.drafts.collectAsStateWithLifecycle()
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.creation_drafts)) }, navigationIcon = { BackButton(onBack) }) },
    ) { padding ->
        val all = drafts ?: return@Scaffold
        if (all.isEmpty()) {
            ScreenMessage(stringResource(R.string.creation_none_title), stringResource(R.string.creation_none_body), Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item(key = "note") {
                Text(
                    stringResource(R.string.creation_drafts_note),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            items(all, key = { it.id }) { draft -> DraftRow(draft, { onOpen(draft) }, { deleting = draft.id }, Modifier.animateItem()) }
        }
    }
    deleting?.let { id ->
        DeleteCreationDialog(
            onDelete = {
                viewModel.delete(id)
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun DraftRow(draft: Creation, onOpen: () -> Unit, onDelete: () -> Unit, modifier: Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
    ) {
        CreationThumbnail(draft, 64.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                draft.caption.trim().ifEmpty { stringResource(R.string.creation_no_caption) },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${stringResource(draft.kind.label)} · ${timeAgo(draft.savedAt)}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        IconButton(onDelete) { Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.creation_delete)) }
    }
}

@Composable
internal fun DeleteCreationDialog(onDelete: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.creation_delete_question)) },
        text = { Text(stringResource(R.string.creation_delete_body)) },
        confirmButton = { TextButton(onDelete) { Text(stringResource(R.string.creation_delete)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.creation_keep)) } },
    )
}

internal val CreationKind.label
    get() = when (this) {
        CreationKind.POST -> R.string.create_choice_post
        CreationKind.REEL -> R.string.create_choice_reel
        CreationKind.STORY -> R.string.creation_story
    }

/** Its first photo, or a picture from its video. */
@Composable
internal fun CreationThumbnail(creation: Creation, size: Dp) {
    val media = creation.media.firstOrNull()
    Box(
        Modifier.size(size).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        Alignment.Center,
    ) {
        when {
            media == null -> Icon(Icons.Outlined.EditNote, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            media.isVideo -> {
                val context = LocalContext.current
                val frame by produceState<ImageBitmap?>(null, media.uri) { value = firstFrame(context, media.uri) }
                frame?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            else -> AsyncImage(media.uri, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

private suspend fun firstFrame(context: Context, uri: String): ImageBitmap? = withContext(Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri.toUri())
        val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, FRAME_SIDE, FRAME_SIDE)
        } else {
            retriever.getFrameAtTime(0)
        }
        frame?.asImageBitmap()
    } catch (_: RuntimeException) {
        // What it throws for a broken file, or one that was just deleted.
        null
    } finally {
        retriever.release()
    }
}

private const val FRAME_SIDE = 256
