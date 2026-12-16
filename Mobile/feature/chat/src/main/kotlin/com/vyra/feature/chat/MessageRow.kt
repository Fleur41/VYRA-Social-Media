package com.vyra.feature.chat

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vyra.core.data.AnsweredStory
import com.vyra.core.data.AttachmentKind
import com.vyra.core.data.ChatAttachment
import com.vyra.core.data.ChatMessage
import com.vyra.core.data.ChatRepository
import com.vyra.core.data.MessageKind
import com.vyra.core.data.QuotedMessage
import com.vyra.core.data.SendFailure
import com.vyra.core.data.SharedPost
import com.vyra.core.data.VideoStatus
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.RemoteImage
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.designsystem.text
import com.vyra.core.ui.PlayIcon
import com.vyra.core.ui.TapToPlayVideo
import com.vyra.core.ui.text
import kotlinx.coroutines.launch
import java.time.Instant
import com.vyra.core.designsystem.R as DesignR

/** The heart a double tap leaves on a message. */
internal const val HEART = "❤️"

@Composable
internal fun MessageRow(
    message: ChatMessage,
    place: Placement,
    inGroup: Boolean,
    onSelect: () -> Unit,
    onHeart: () -> Unit,
    onOpen: (ChatAttachment) -> Unit,
    onUser: (String) -> Unit,
    onPost: (String) -> Unit,
    onRetry: () -> Unit,
    onDiscard: () -> Unit,
    voices: VoicePlayer,
    files: FileOpener,
) {
    if (message.kind == MessageKind.SYSTEM) {
        Text(
            message.text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp),
        )
        return
    }
    val sender = message.sender
    val name = sender?.name ?: stringResource(R.string.deleted_account)
    val openSender = if (sender != null) Modifier.clickable { onUser(sender.username) } else Modifier
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = if (message.isOwn) Arrangement.End else Arrangement.Start,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = if (place.joinsOlder) 1.dp else 6.dp, bottom = if (place.joinsNewer) 1.dp else 6.dp),
    ) {
        if (!message.isOwn) {
            // The photo goes by the last message of a group, as the sender's name goes over the first.
            Box(Modifier.width(36.dp)) {
                if (!place.joinsNewer) {
                    Box(Modifier.clip(CircleShape).then(openSender)) { Avatar(sender?.avatarUrl, name, 28.dp) }
                }
            }
        }
        Column(horizontalAlignment = if (message.isOwn) Alignment.End else Alignment.Start) {
            if (inGroup && !message.isOwn && !place.joinsOlder) {
                Text(
                    name,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(start = 12.dp, bottom = 2.dp).then(openSender),
                )
            }
            Bubble(message, bubbleShape(message.isOwn, place), onSelect, onHeart, onOpen, onPost, voices, files)
            if (message.reactions.isNotEmpty()) Reactions(message, onSelect)
            when (val failure = message.failure) {
                null -> if (!message.isSent) {
                    Text(
                        stringResource(R.string.sending),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                else -> Failed(failure, onRetry, onDiscard)
            }
        }
    }
}

private val ROUND = 20.dp
private val JOINED = 4.dp

/** Round all over, except a tighter corner on the sender's side where it touches the next bubble of its group. */
private fun bubbleShape(isOwn: Boolean, place: Placement): RoundedCornerShape {
    val top = if (place.joinsOlder) JOINED else ROUND
    val bottom = if (place.joinsNewer) JOINED else ROUND
    return if (isOwn) {
        RoundedCornerShape(topStart = ROUND, topEnd = top, bottomEnd = bottom, bottomStart = ROUND)
    } else {
        RoundedCornerShape(topStart = top, topEnd = ROUND, bottomEnd = ROUND, bottomStart = bottom)
    }
}

@Composable
private fun Bubble(
    message: ChatMessage,
    shape: RoundedCornerShape,
    onSelect: () -> Unit,
    onHeart: () -> Unit,
    onOpen: (ChatAttachment) -> Unit,
    onPost: (String) -> Unit,
    voices: VoicePlayer,
    files: FileOpener,
) {
    val colors = MaterialTheme.colorScheme
    val brush = if (message.isOwn) VyraColors.Action else SolidColor(colors.surfaceContainerHigh)
    val options = stringResource(R.string.message_options)
    val heart = stringResource(R.string.heart_message)
    // The exact time isn't on the bubble any more; a screen reader still hears it.
    val sentAt = clockTime(message.createdAt)
    val time = Modifier.semantics { stateDescription = sentAt }
    if (message.isUnsent) {
        Text(
            stringResource(R.string.message_unsent),
            color = colors.onSurfaceVariant,
            fontStyle = FontStyle.Italic,
            modifier = time
                .clip(shape)
                .border(1.dp, colors.outlineVariant, shape)
                .combinedClickable(onLongClickLabel = options, onLongClick = onSelect, onClick = {})
                .padding(horizontal = 14.dp, vertical = 10.dp),
        )
        return
    }
    val attachment = message.attachment
    val post = message.post
    // What a tap does. Holding always shows the options.
    val canOpen = attachment != null && attachment.videoStatus == VideoStatus.READY &&
        (attachment.kind == AttachmentKind.PHOTO || attachment.kind == AttachmentKind.VIDEO)
    val isFile = attachment?.kind == AttachmentKind.FILE
    val click: () -> Unit = {
        when {
            post != null -> onPost(post.id)
            canOpen -> onOpen(attachment)
            isFile -> files.open(attachment)
        }
    }
    if (attachment == null && post == null && message.quoted == null && message.kind == MessageKind.TEXT &&
        isJustEmoji(message.text)
    ) {
        Text(
            message.text.trim(),
            fontSize = 40.sp,
            lineHeight = 48.sp,
            modifier = time
                .combinedClickable(
                    enabled = message.isSent,
                    onLongClickLabel = options,
                    onLongClick = onSelect,
                    onDoubleClick = onHeart,
                    onClick = {},
                )
                .semantics { customActions = listOf(CustomAccessibilityAction(heart) { onHeart(); true }) }
                .padding(horizontal = 4.dp),
        )
        return
    }
    CompositionLocalProvider(LocalContentColor provides if (message.isOwn) Color.White else colors.onSurface) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = time
                .widthIn(max = 280.dp)
                .clip(shape)
                .background(brush)
                .combinedClickable(
                    enabled = message.isSent,
                    onClickLabel = when {
                        canOpen -> stringResource(R.string.open_photo)
                        isFile -> stringResource(R.string.open_file)
                        else -> null
                    },
                    onLongClickLabel = options,
                    onLongClick = onSelect,
                    onDoubleClick = onHeart,
                    onClick = click,
                )
                .semantics { customActions = listOf(CustomAccessibilityAction(heart) { onHeart(); true }) }
                .padding(if (onlyText(message)) 4.dp else 6.dp),
        ) {
            message.quoted?.let { Quoted(it) }
            if (message.kind == MessageKind.STORY_REPLY) Story(message.story, message.isOwn)
            if (message.kind == MessageKind.POST) Post(post)
            if (attachment != null) Attachment(message, attachment, voices, files)
            if (message.text.isNotBlank()) {
                Text(linked(message.text), Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            }
        }
    }
}

private fun onlyText(message: ChatMessage) =
    message.attachment == null && message.post == null && message.quoted == null && message.kind == MessageKind.TEXT

private val LINK = Regex("""https?://[^\s<>"]+""")

/** Web addresses open in the browser. */
@Composable
private fun linked(text: String) = remember(text) {
    val style = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))
    buildAnnotatedString {
        append(text)
        LINK.findAll(text).forEach { match ->
            // "See https://vyra.example." ends with a full stop that isn't part of it.
            val url = match.value.trimEnd('.', ',', ')', '!', '?', ';', ':')
            addLink(LinkAnnotation.Url(url, style), match.range.first, match.range.first + url.length)
        }
    }
}

@Composable
private fun Quoted(quoted: QuotedMessage) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .background(LocalContentColor.current.copy(alpha = 0.12f))
            .height(IntrinsicSize.Min),
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(LocalContentColor.current.copy(alpha = 0.6f)))
        Column(Modifier.padding(top = 6.dp, bottom = 6.dp, end = 10.dp)) {
            quoted.sender?.let { Text(it.name, style = MaterialTheme.typography.labelMedium) }
            Text(
                when {
                    quoted.isUnsent -> stringResource(R.string.message_unsent)
                    quoted.text.isNotBlank() -> quoted.text
                    quoted.kind == MessageKind.POST -> stringResource(R.string.a_post)
                    else -> stringResource(R.string.a_file)
                },
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Story(story: AnsweredStory?, isOwn: Boolean) {
    Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(if (isOwn) R.string.replied_to_story else R.string.replied_to_your_story),
            style = MaterialTheme.typography.labelMedium,
        )
        when {
            story?.isAvailable != true ->
                Text(stringResource(R.string.story_unavailable), style = MaterialTheme.typography.bodySmall)
            story.imageUrl != null ->
                RemoteImage(story.imageUrl, null, Modifier.size(90.dp, 140.dp).clip(MaterialTheme.shapes.small))
        }
    }
}

@Composable
private fun Post(post: SharedPost?) {
    if (post == null) {
        Text(
            stringResource(R.string.post_unavailable),
            fontStyle = FontStyle.Italic,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
        return
    }
    Column(Modifier.width(240.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = 6.dp, top = 4.dp),
        ) {
            Avatar(post.author.avatarUrl, post.author.name, 24.dp)
            Text(post.author.username, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (post.imageUrl != null) {
            RemoteImage(post.imageUrl, null, Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.small))
        }
        if (post.caption.isNotBlank()) {
            Text(
                post.caption,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
    }
}

@Composable
private fun Attachment(message: ChatMessage, attachment: ChatAttachment, voices: VoicePlayer, files: FileOpener) {
    val uploaded = message.uploaded
    val label = stringResource(attachment.kind.label)
    when (attachment.kind) {
        AttachmentKind.PHOTO -> RemoteImage(
            attachment.url,
            label,
            Modifier
                .width(240.dp)
                .aspectRatio(attachment.aspectRatio.coerceIn(0.6f, 1.91f))
                .clip(MaterialTheme.shapes.small)
                .background(Color.Black.copy(alpha = 0.2f)),
            save = false,
        )
        AttachmentKind.VIDEO -> Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .width(240.dp)
                .aspectRatio(1.4f)
                .clip(MaterialTheme.shapes.small)
                .background(Color.Black)
                .semantics { contentDescription = label },
        ) {
            when {
                uploaded != null ->
                    LinearProgressIndicator(progress = { uploaded }, modifier = Modifier.padding(horizontal = 24.dp))
                attachment.videoStatus == VideoStatus.READY -> PlayIcon()
                else -> Text(
                    stringResource(
                        if (attachment.videoStatus == VideoStatus.FAILED) R.string.chat_video_failed else R.string.chat_video_preparing,
                    ),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        AttachmentKind.VOICE -> Voice(message, attachment, voices)
        AttachmentKind.FILE -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.widthIn(min = 180.dp).padding(8.dp),
        ) {
            if (files.opening == attachment.id && attachment.id.isNotEmpty()) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
            } else {
                Icon(Icons.AutoMirrored.Outlined.InsertDriveFile, contentDescription = null)
            }
            Column {
                Text(attachment.name.ifBlank { label }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (attachment.size > 0) {
                    Text(
                        android.text.format.Formatter.formatShortFileSize(LocalContext.current, attachment.size),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

/** Play and pause, how far it's got, and how long it is. Only sent ones can be played. */
@Composable
private fun Voice(message: ChatMessage, attachment: ChatAttachment, voices: VoicePlayer) {
    val isCurrent = voices.current == message.key
    val playing = isCurrent && voices.isPlaying
    val total = attachment.seconds?.toLong() ?: 0L
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.width(220.dp),
    ) {
        IconButton(onClick = { voices.toggle(message.key, attachment.url) }, enabled = message.isSent) {
            Icon(
                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                stringResource(if (playing) R.string.voice_pause else R.string.voice_play),
            )
        }
        Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LinearProgressIndicator(
                progress = { if (isCurrent) voices.progress else 0f },
                color = LocalContentColor.current,
                trackColor = LocalContentColor.current.copy(alpha = 0.3f),
                drawStopIndicator = {},
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                when {
                    isCurrent && voices.hasFailed -> stringResource(R.string.voice_failed)
                    isCurrent && voices.position > 0 -> duration(voices.position)
                    else -> duration(total)
                },
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun Reactions(message: ChatMessage, onClick: () -> Unit) {
    // Tucked under the bubble's edge, as on Instagram.
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.offset(y = (-6).dp).padding(horizontal = 8.dp),
    ) {
        message.reactions.values.groupingBy { it }.eachCount().forEach { (emoji, count) ->
            Text(
                if (count > 1) "$emoji $count" else emoji,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
                    .clip(CircleShape)
                    .background(
                        if (emoji == message.myReaction) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                    )
                    .clickable(onClick = onClick)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun Failed(failure: SendFailure, onRetry: () -> Unit, onDiscard: () -> Unit) {
    val reason = when (failure) {
        is SendFailure.Refused -> failure.error.text()
        SendFailure.UnreadablePhoto -> stringResource(R.string.chat_photo_unreadable)
        is SendFailure.BadVideo -> failure.problem.text(ChatRepository.MAX_VIDEO_SECONDS)
        is SendFailure.BadFile -> failure.problem.text()
    }
    Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(max = 300.dp)) {
        Text(
            stringResource(R.string.not_sent) + " " + reason,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.End,
        )
        Row {
            // The same file would fail the same way.
            if (failure is SendFailure.Refused) TextButton(onRetry) { Text(stringResource(DesignR.string.retry)) }
            TextButton(onDiscard) { Text(stringResource(R.string.delete)) }
        }
    }
}

/** What you can do with a message: react, answer, copy, take it back, delete or report it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MessageSheet(
    message: ChatMessage,
    canAnswer: Boolean,
    viewModel: ChatViewModel,
    onReport: (ChatMessage) -> Unit,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val choose = { action: () -> Unit ->
        {
            onDismiss()
            action()
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 8.dp)) {
            if (!message.isUnsent && canAnswer) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), Arrangement.SpaceBetween) {
                    ChatRepository.REACTIONS.forEach { emoji ->
                        val label = stringResource(R.string.react_with, emoji)
                        val chosen = emoji == message.myReaction
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(CircleShape)
                                .background(if (chosen) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .clickable(role = Role.Button, onClick = choose { viewModel.react(message, emoji) })
                                .semantics {
                                    contentDescription = label
                                    selected = chosen
                                },
                        ) { Text(emoji, fontSize = 24.sp) }
                    }
                }
                Option(Icons.AutoMirrored.Outlined.Reply, stringResource(R.string.reply), choose { viewModel.quote(message) })
            }
            if (message.text.isNotBlank()) {
                val copy = {
                    val clip = ClipData.newPlainText(null, message.text)
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(clip))
                        onDismiss()
                    }
                    Unit
                }
                Option(Icons.Outlined.ContentCopy, stringResource(R.string.copy_text), copy)
            }
            val isRecent = message.createdAt > Instant.now() - ChatRepository.UNSEND_WINDOW
            if (message.isOwn && !message.isUnsent && isRecent) {
                Option(Icons.AutoMirrored.Outlined.Undo, stringResource(R.string.unsend), choose { viewModel.unsend(message) })
            }
            Option(Icons.Outlined.Delete, stringResource(R.string.delete_for_me), choose { viewModel.hide(message) })
            if (!message.isOwn && !message.isUnsent && message.sender != null) {
                Option(Icons.Outlined.Flag, stringResource(R.string.report), choose { onReport(message) })
            }
        }
    }
}

@Composable
private fun Option(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
    ) {
        Icon(icon, contentDescription = null)
        Text(text)
    }
}

/** A photo or video over the whole screen. */
@Composable
internal fun MediaViewer(attachment: ChatAttachment, onClose: () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val label = stringResource(attachment.kind.label)
            if (attachment.kind == AttachmentKind.VIDEO) {
                TapToPlayVideo(attachment.url, posterUrl = null, label, Modifier.fillMaxSize(), playAtOnce = true)
            } else {
                RemoteImage(attachment.url, label, Modifier.fillMaxSize(), ContentScale.Fit, save = false)
            }
            IconButton(onClose, Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(8.dp)) {
                Icon(Icons.Filled.Close, stringResource(R.string.close), tint = Color.White)
            }
        }
    }
}
