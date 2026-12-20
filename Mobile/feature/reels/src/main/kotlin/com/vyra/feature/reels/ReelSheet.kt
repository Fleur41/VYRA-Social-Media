package com.vyra.feature.reels

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vyra.core.data.Post
import com.vyra.core.data.PostTool
import com.vyra.core.data.ShareChannel
import com.vyra.core.data.ToolAccess
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.R as DesignR
import com.vyra.core.designsystem.text
import com.vyra.core.ui.R as UiR

/**
 * What a long press on a reel offers. Saving, sharing and the like show at once; downloads,
 * translation and finding similar reels follow when the server says they're allowed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReelSheet(
    sheet: ReelsViewModel.Sheet,
    translation: ReelsViewModel.Translation?,
    viewModel: ReelsViewModel,
    onDownload: (Post, audioOnly: Boolean) -> Unit,
    onSimilar: (String) -> Unit,
    onReport: (Post) -> Unit,
    onSend: (Post) -> Unit,
    onEdit: (Post) -> Unit,
    onInsights: (Post) -> Unit,
) {
    val reel = sheet.post
    val context = LocalContext.current
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    val close = viewModel::closeSheet
    ModalBottomSheet(onDismissRequest = close) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 8.dp)) {
            SheetItem(
                icon = if (reel.isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                label = stringResource(if (reel.isSaved) UiR.string.unsave else UiR.string.save),
            ) {
                viewModel.actions.toggleSave(reel)
                close()
            }
            SheetItem(Icons.AutoMirrored.Outlined.Send, stringResource(UiR.string.send_post)) {
                close()
                onSend(reel)
            }
            val chooserTitle = stringResource(R.string.share_reel)
            val shareText = stringResource(R.string.share_reel_text, reel.author.username)
            SheetItem(Icons.Outlined.Share, stringResource(R.string.share_outside)) {
                viewModel.share(reel, ShareChannel.EXTERNAL) { link -> context.shareText("$shareText\n$link", chooserTitle) }
            }
            SheetItem(Icons.Outlined.Link, stringResource(R.string.copy_link)) {
                viewModel.share(reel, ShareChannel.COPY_LINK) { link -> context.copy(link) }
            }
            if (reel.isOwn) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                SheetItem(Icons.Outlined.BarChart, stringResource(UiR.string.view_insights)) {
                    close()
                    onInsights(reel)
                }
                SheetItem(Icons.Outlined.Edit, stringResource(R.string.edit_reel)) {
                    close()
                    onEdit(reel)
                }
                SheetItem(Icons.Outlined.Archive, stringResource(UiR.string.archive_post)) {
                    close()
                    viewModel.actions.toggleArchive(reel)
                }
                SheetItem(Icons.Outlined.Delete, stringResource(R.string.delete_reel), danger = true) {
                    confirmingDelete = true
                }
            } else {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Tools(sheet, translation, viewModel, onDownload, onSimilar)
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                SheetItem(Icons.Outlined.VisibilityOff, stringResource(UiR.string.not_interested)) {
                    close()
                    viewModel.actions.hide(reel)
                }
                SheetItem(Icons.Outlined.Flag, stringResource(UiR.string.report), danger = true) {
                    close()
                    onReport(reel)
                }
            }
        }
    }
    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text(stringResource(R.string.delete_reel_question)) },
            text = { Text(stringResource(UiR.string.delete_post_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingDelete = false
                        close()
                        viewModel.actions.delete(reel)
                    },
                ) { Text(stringResource(UiR.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) { Text(stringResource(UiR.string.cancel)) }
            },
        )
    }
}

/** The actions the server decides on. */
@Composable
private fun Tools(
    sheet: ReelsViewModel.Sheet,
    translation: ReelsViewModel.Translation?,
    viewModel: ReelsViewModel,
    onDownload: (Post, audioOnly: Boolean) -> Unit,
    onSimilar: (String) -> Unit,
) {
    val reel = sheet.post
    when {
        sheet.failed -> {
            ErrorMessage(
                stringResource(R.string.tools_failed),
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            SheetItem(null, stringResource(DesignR.string.retry), onClick = viewModel::retryTools)
            return
        }
        sheet.tools == null -> {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp))
            }
            return
        }
    }
    ToolItem(
        access = sheet.access(PostTool.DOWNLOAD_MEDIA),
        icon = Icons.Outlined.Download,
        label = stringResource(R.string.download_video),
    ) { onDownload(reel, false) }
    ToolItem(
        access = sheet.access(PostTool.DOWNLOAD_AUDIO),
        icon = Icons.Outlined.MusicNote,
        label = stringResource(R.string.download_sound),
    ) { onDownload(reel, true) }
    val translateLabel = when {
        translation?.text == null -> R.string.translate_caption
        translation.shown -> R.string.show_original
        else -> R.string.show_translation
    }
    ToolItem(
        access = sheet.access(PostTool.TRANSLATE),
        icon = Icons.Outlined.Translate,
        label = stringResource(translateLabel),
    ) { viewModel.translate(reel) }
    ToolItem(
        access = sheet.access(PostTool.FIND_SIMILAR),
        icon = Icons.Outlined.ImageSearch,
        label = stringResource(R.string.find_similar),
    ) {
        viewModel.closeSheet()
        onSimilar(reel.id)
    }
}

@Composable
private fun ToolItem(access: ToolAccess, icon: ImageVector, label: String, onClick: () -> Unit) {
    val why = when (access) {
        ToolAccess.ALLOWED -> null
        ToolAccess.TURNED_OFF -> R.string.creator_turned_off_downloads
        ToolAccess.NOT_ORIGINAL -> R.string.sound_not_original
        ToolAccess.NOT_READY -> R.string.video_not_ready
        ToolAccess.HIDDEN -> return
    }
    SheetItem(icon, label, why = why?.let { stringResource(it) }, onClick = onClick)
}

@Composable
private fun SheetItem(
    icon: ImageVector?,
    label: String,
    why: String? = null,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val enabled = why == null
    val color = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
        danger -> MaterialTheme.colorScheme.error
        else -> Color.Unspecified
    }
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = why?.let { { Text(it) } },
        leadingContent = icon?.let { { Icon(it, contentDescription = null) } },
        colors = ListItemDefaults.colors(
            headlineColor = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurface else color,
            leadingIconColor = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else color,
        ),
        modifier = Modifier
            .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .semantics {
                role = Role.Button
                if (!enabled) disabled()
            },
    )
}

private fun Context.shareText(text: String, title: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(send, title))
}

private fun Context.copy(link: String) {
    val clipboard = getSystemService(android.content.ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(link, link))
}

/** Android 13 and later show their own confirmation when something is copied. */
internal val systemConfirmsCopy = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
