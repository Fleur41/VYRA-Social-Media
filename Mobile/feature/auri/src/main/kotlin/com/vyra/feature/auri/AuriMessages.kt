package com.vyra.feature.auri

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PostAdd
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vyra.core.data.AuriDraft
import com.vyra.core.data.AuriDraftKind
import com.vyra.core.data.AuriDraftStatus
import com.vyra.core.data.AuriFeedback
import com.vyra.core.data.AuriMessage
import com.vyra.core.data.AuriReplyStatus
import com.vyra.core.data.Destination
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.ui.LoadingRow

@Composable
internal fun Messages(state: AuriState, viewModel: AuriViewModel, onOpen: (Destination) -> Unit) {
    val list = rememberLazyListState()
    // The newest message is at the bottom; scrolled to the top, older ones load.
    LaunchedEffect(list, state.next) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            if (last >= state.messages.size - 3) viewModel.loadMore()
        }
    }
    // A new question goes to the bottom, where the reply appears.
    LaunchedEffect(state.messages.firstOrNull()?.id) { list.animateScrollToItem(0) }
    val latestReply = state.messages.firstOrNull { !it.isOwn }?.id
    LazyColumn(
        state = list,
        reverseLayout = true,
        // A short conversation sits just above the box, where the reply appears.
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom),
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
    ) {
        items(state.messages, key = { it.id }) { message ->
            if (message.isOwn) {
                Question(message)
            } else {
                Reply(
                    message = message,
                    isLatest = message.id == latestReply && !state.writing,
                    busyDrafts = state.busyDrafts,
                    viewModel = viewModel,
                    onOpen = onOpen,
                )
            }
        }
        if (state.loadingMore) item(key = "more") { LoadingRow() }
    }
}

@Composable
private fun Question(message: AuriMessage) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        // Your own words in a purple bubble, as your messages on Instagram.
        Box(
            Modifier
                .widthIn(max = 300.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(VyraColors.Action),
        ) {
            SelectionContainer {
                Text(message.text, style = MaterialTheme.typography.bodyLarge, color = Color.White, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
            }
        }
    }
}

@Composable
private fun Reply(
    message: AuriMessage,
    isLatest: Boolean,
    busyDrafts: Set<String>,
    viewModel: AuriViewModel,
    onOpen: (Destination) -> Unit,
) {
    var reporting by rememberSaveable { mutableStateOf(false) }
    val writing = message.status == AuriReplyStatus.STREAMING
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Orb(24)
            Text(stringResource(R.string.auri), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
        if (writing && message.text.isEmpty()) {
            val label = stringResource(R.string.writing)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else if (message.text.isNotEmpty()) {
            val muted = message.status == AuriReplyStatus.REFUSED || message.status == AuriReplyStatus.FAILED
            SelectionContainer {
                Text(
                    message.text,
                    style = MaterialTheme.typography.bodyLarge,
                    fontStyle = if (muted) FontStyle.Italic else null,
                    color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    // Read out once it's finished, not word by word.
                    modifier = if (!writing) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
                )
            }
        }
        statusNote(message.status)?.let { note ->
            Text(note, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        message.drafts.forEach { draft ->
            DraftCard(
                draft = draft,
                busy = draft.id in busyDrafts,
                onConfirm = { viewModel.confirm(draft) },
                onCancel = { viewModel.cancel(draft) },
                onEdit = { viewModel.editDraft(draft, it) },
                onOpen = onOpen,
            )
        }
        // Only saved replies can be rated, reported or written again.
        if (!writing && !message.id.startsWith("local-")) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FeedbackButton(
                    selected = message.feedback == AuriFeedback.UP,
                    icon = if (message.feedback == AuriFeedback.UP) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                    label = stringResource(R.string.helpful),
                ) { viewModel.feedback(message, AuriFeedback.UP) }
                FeedbackButton(
                    selected = message.feedback == AuriFeedback.DOWN,
                    icon = if (message.feedback == AuriFeedback.DOWN) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown,
                    label = stringResource(R.string.not_helpful),
                ) { viewModel.feedback(message, AuriFeedback.DOWN) }
                FeedbackButton(
                    selected = message.feedback == AuriFeedback.REPORT,
                    icon = Icons.Outlined.Flag,
                    label = stringResource(if (message.feedback == AuriFeedback.REPORT) R.string.reported_short else R.string.report),
                ) { if (message.feedback != AuriFeedback.REPORT) reporting = true }
                if (isLatest) {
                    IconButton(onClick = { viewModel.retry(message) }) {
                        Icon(Icons.Outlined.Refresh, stringResource(R.string.retry_reply))
                    }
                }
            }
        }
    }
    if (reporting) {
        ReportDialog(
            onReport = {
                reporting = false
                viewModel.feedback(message, AuriFeedback.REPORT, it)
            },
            onDismiss = { reporting = false },
        )
    }
}

@Composable
private fun statusNote(status: AuriReplyStatus): String? = when (status) {
    AuriReplyStatus.STOPPED -> stringResource(R.string.status_stopped)
    AuriReplyStatus.TRUNCATED -> stringResource(R.string.status_truncated)
    AuriReplyStatus.FAILED -> stringResource(R.string.status_failed)
    else -> null
}

@Composable
private fun FeedbackButton(selected: Boolean, icon: ImageVector, label: String, onClick: () -> Unit) {
    val description = if (selected) stringResource(R.string.feedback_selected, label) else label
    IconButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = description }) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** A draft from AURI. Nothing happens until it's confirmed here. */
@Composable
private fun DraftCard(
    draft: AuriDraft,
    busy: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onEdit: (String) -> Unit,
    onOpen: (Destination) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(draft.icon(), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(draft.title(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            }
            if (draft.text.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
                    Text(draft.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth().padding(12.dp))
                }
            }
            when (draft.status) {
                AuriDraftStatus.PROPOSED -> {
                    Text(
                        stringResource(R.string.draft_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = onConfirm,
                            enabled = !busy,
                            colors = ButtonDefaults.buttonColors(containerColor = VyraColors.Violet, contentColor = Color.White),
                        ) { Text(stringResource(R.string.confirm)) }
                        if (draft.canEdit) {
                            OutlinedButton(onClick = { editing = true }, enabled = !busy) { Text(stringResource(R.string.edit)) }
                        }
                        TextButton(onClick = onCancel, enabled = !busy) { Text(stringResource(R.string.cancel)) }
                        if (busy) CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    }
                }
                AuriDraftStatus.CONFIRMED -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Color(0xFF14B88A), modifier = Modifier.size(20.dp))
                    Text(stringResource(R.string.draft_done), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    draft.opens?.let { destination ->
                        TextButton(onClick = { onOpen(destination) }) { Text(stringResource(R.string.open)) }
                    }
                }
                AuriDraftStatus.CANCELLED -> Ended(stringResource(R.string.draft_cancelled))
                AuriDraftStatus.EXPIRED -> Ended(stringResource(R.string.draft_expired))
                AuriDraftStatus.FAILED -> Text(
                    stringResource(R.string.draft_failed, draft.error.ifBlank { "?" }),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
    if (editing) {
        EditDialog(
            draft = draft,
            onSave = {
                editing = false
                onEdit(it)
            },
            onDismiss = { editing = false },
        )
    }
}

@Composable
private fun Ended(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun AuriDraft.icon(): ImageVector = when (kind) {
    AuriDraftKind.CREATE_POST -> Icons.Outlined.PostAdd
    AuriDraftKind.SEND_MESSAGE -> Icons.Outlined.ChatBubbleOutline
    AuriDraftKind.FOLLOW_USER -> Icons.Outlined.PersonAdd
    AuriDraftKind.JOIN_MISSION -> Icons.Outlined.EmojiEvents
    AuriDraftKind.JOIN_COMMUNITY -> Icons.Outlined.Groups
    AuriDraftKind.RESPOND_OPPORTUNITY -> Icons.Outlined.Campaign
    AuriDraftKind.SHARE_POST -> Icons.Outlined.Share
    null -> Icons.Filled.AutoAwesome
}

/** In the app's language; names come as their owners wrote them. */
@Composable
private fun AuriDraft.title(): String = when (kind) {
    AuriDraftKind.CREATE_POST -> stringResource(
        if (visibility == "public" || visibility.isEmpty()) R.string.draft_post else R.string.draft_post_limited,
    )
    AuriDraftKind.SEND_MESSAGE -> stringResource(R.string.draft_message, username)
    AuriDraftKind.FOLLOW_USER -> stringResource(R.string.draft_follow, username)
    AuriDraftKind.JOIN_MISSION -> stringResource(R.string.draft_mission, subject)
    AuriDraftKind.JOIN_COMMUNITY -> stringResource(R.string.draft_community, subject)
    AuriDraftKind.RESPOND_OPPORTUNITY -> stringResource(R.string.draft_opportunity, subject)
    AuriDraftKind.SHARE_POST -> stringResource(R.string.draft_share, username)
    null -> label
}

@Composable
private fun EditDialog(draft: AuriDraft, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(draft.text) }
    val limit = if (draft.kind == AuriDraftKind.CREATE_POST) CAPTION_LIMIT else MESSAGE_LIMIT
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(draft.title()) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(limit) },
                minLines = 3,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(text) }, enabled = text.isNotBlank() && text != draft.text) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ReportDialog(onReport: (String) -> Unit, onDismiss: () -> Unit) {
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.report_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.report_body))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(REPORT_LIMIT) },
                    label = { Text(stringResource(R.string.report_note)) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onReport(note) }) { Text(stringResource(R.string.report)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private const val CAPTION_LIMIT = 2200
private const val MESSAGE_LIMIT = 1000
private const val REPORT_LIMIT = 500
