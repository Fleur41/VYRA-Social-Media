package com.vyra.feature.create

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.AppError
import com.vyra.core.data.Creation
import com.vyra.core.data.CreationKind
import com.vyra.core.data.Outbox
import com.vyra.core.data.Upload
import com.vyra.core.data.UploadStatus
import com.vyra.core.designsystem.reason
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.vyra.core.designsystem.R as DesignR

@HiltViewModel
class UploadsViewModel @Inject constructor(private val outbox: Outbox) : ViewModel() {
    /** Those that need a decision first. */
    val uploads: StateFlow<List<Upload>> = outbox.uploads
        .map { all -> all.sortedByDescending { it.status == UploadStatus.FAILED } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun retry(id: String) {
        viewModelScope.launch { outbox.retry(id) }
    }

    /** [onDraft] is called unless it was too late to stop. */
    fun toDraft(id: String, onDraft: () -> Unit = {}) {
        viewModelScope.launch { if (outbox.toDraft(id)) onDraft() }
    }

    fun delete(id: String) {
        viewModelScope.launch { outbox.delete(id) }
    }
}

/** What's on its way to the server, above the tabs. Takes no space while there is nothing. */
@Composable
fun UploadsBar(onEdit: (Creation) -> Unit, viewModel: UploadsViewModel = hiltViewModel()) {
    val uploads by viewModel.uploads.collectAsStateWithLifecycle()
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).animateContentSize()) {
        uploads.take(MAX_ROWS).forEach { upload ->
            val id = upload.creation.id
            UploadRow(
                upload = upload,
                onRetry = { viewModel.retry(id) },
                onEdit = { viewModel.toDraft(id) { onEdit(upload.creation) } },
                onStop = { viewModel.toDraft(id) },
                onDelete = { deleting = id },
            )
        }
        val more = uploads.size - MAX_ROWS
        if (more > 0) {
            Text(
                pluralStringResource(R.plurals.creation_more_uploads, more, more),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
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

private const val MAX_ROWS = 2

@Composable
private fun UploadRow(upload: Upload, onRetry: () -> Unit, onEdit: () -> Unit, onStop: () -> Unit, onDelete: () -> Unit) {
    val failed = upload.status == UploadStatus.FAILED
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
    ) {
        CreationThumbnail(upload.creation, 40.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(if (failed) upload.creation.kind.failed else upload.creation.kind.sharing),
                style = MaterialTheme.typography.labelLarge,
                // Said aloud when it changes, but not at every percent.
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            when (upload.status) {
                // Photos count once they're whole, so until the first one is, the bar only shows that it's busy.
                UploadStatus.SENDING ->
                    if (upload.progress == 0f) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(progress = { upload.progress }, modifier = Modifier.fillMaxWidth())
                    }
                UploadStatus.FINISHING -> LinearProgressIndicator(Modifier.fillMaxWidth())
                UploadStatus.WAITING -> Note(
                    when (upload.error) {
                        null -> stringResource(R.string.creation_waiting)
                        AppError.Offline -> stringResource(R.string.creation_waiting_connection)
                        else -> stringResource(R.string.creation_waiting_again)
                    },
                )
                UploadStatus.FAILED -> Note((upload.error ?: AppError.Unexpected).reason(), isError = true)
            }
        }
        if (failed) TextButton(onRetry) { Text(stringResource(DesignR.string.retry)) }
        // The server is making the post already.
        if (upload.status == UploadStatus.FINISHING) Box(Modifier.padding(8.dp)) else UploadMenu(failed, onEdit, onStop, onDelete)
    }
}

@Composable
private fun Note(text: String, isError: Boolean = false) {
    Text(
        text,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun UploadMenu(failed: Boolean, onEdit: () -> Unit, onStop: () -> Unit, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val choose = { action: () -> Unit ->
        {
            open = false
            action()
        }
    }
    Box {
        IconButton({ open = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.creation_upload_options)) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            if (failed) DropdownMenuItem({ Text(stringResource(R.string.creation_edit)) }, choose(onEdit))
            DropdownMenuItem({ Text(stringResource(if (failed) R.string.creation_keep_draft else R.string.creation_stop)) }, choose(onStop))
            DropdownMenuItem({ Text(stringResource(R.string.creation_delete)) }, choose(onDelete))
        }
    }
}

private val CreationKind.sharing
    get() = when (this) {
        CreationKind.POST -> R.string.creation_sharing_post
        CreationKind.REEL -> R.string.creation_sharing_reel
        CreationKind.STORY -> R.string.creation_sharing_story
    }

private val CreationKind.failed
    get() = when (this) {
        CreationKind.POST -> R.string.creation_failed_post
        CreationKind.REEL -> R.string.creation_failed_reel
        CreationKind.STORY -> R.string.creation_failed_story
    }
