package com.vyra.feature.posts

import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.Comment
import com.vyra.core.data.CommentLikes
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LikeRed
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.compactNumber
import com.vyra.core.ui.RetryRow
import com.vyra.core.ui.UserText
import com.vyra.core.ui.appError
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import com.vyra.core.ui.timeAgo
import kotlinx.coroutines.flow.Flow

/** The comments and their open threads, as rows of a list. */
internal fun LazyListScope.commentItems(
    items: LazyPagingItems<Comment>,
    threads: Map<String, Flow<PagingData<Comment>>>,
    canReply: Boolean,
    commentsEnabled: Boolean,
    controller: CommentsController,
    myId: String?,
    likes: Map<String, CommentLikes>,
    onUser: (String) -> Unit,
    onReport: (Comment) -> Unit,
) {
    val report = { comment: Comment -> if (myId != null && comment.author.id != myId) ({ onReport(comment) }) else null }
    pagingStatus(items) { NoComments(commentsEnabled) }
    items(items.itemCount, key = items.itemKey { it.id }) { index ->
        items[index]?.let { comment -> Thread(comment, threads[comment.id], canReply, controller, likes, onUser, report) }
    }
    pagingFooter(items)
}

@Composable
private fun NoComments(enabled: Boolean) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
    ) {
        Text(
            stringResource(if (enabled) R.string.no_comments_title else R.string.comments_off),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        if (enabled) {
            Text(stringResource(R.string.no_comments_body), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Thread(
    comment: Comment,
    replies: Flow<PagingData<Comment>>?,
    canReply: Boolean,
    controller: CommentsController,
    likes: Map<String, CommentLikes>,
    onUser: (String) -> Unit,
    report: (Comment) -> (() -> Unit)?,
) {
    val likesOf = { c: Comment -> likes[c.id] ?: CommentLikes(c.isLiked, c.likeCount) }
    CommentRow(
        comment = comment,
        likes = likesOf(comment),
        onLike = { controller.toggleLike(comment) },
        onUser = onUser,
        onReply = if (canReply && !comment.needsApproval) ({ controller.replyTo(comment, comment.id) }) else null,
        onDelete = { controller.delete(comment, threadId = null) },
        onApprove = { controller.approve(comment, threadId = null) },
        onReport = report(comment),
    )
    if (replies != null) {
        val items = replies.collectAsLazyPagingItems()
        // Threads are short. A long one grows by a page each time its end is drawn.
        Column(Modifier.padding(start = 44.dp)) {
            for (index in 0 until items.itemCount) {
                items[index]?.let { reply ->
                    CommentRow(
                        comment = reply,
                        likes = likesOf(reply),
                        onLike = { controller.toggleLike(reply) },
                        onUser = onUser,
                        onReply = if (canReply && !reply.needsApproval) ({ controller.replyTo(reply, comment.id) }) else null,
                        onDelete = { controller.delete(reply, threadId = comment.id) },
                        onApprove = { controller.approve(reply, threadId = comment.id) },
                        onReport = report(reply),
                        small = true,
                    )
                }
            }
            if (items.loadState.refresh is LoadState.Loading || items.loadState.append is LoadState.Loading) LoadingRow()
            items.loadState.refresh.appError?.let { RetryRow(it, items::retry) }
        }
    }
    val allReplies = comment.replyCount + comment.pendingReplies
    if (allReplies > 0) {
        // A short line, then the count, as on Instagram.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .padding(start = 60.dp)
                .clickable { controller.toggleThread(comment.id) }
                .heightIn(min = 40.dp)
                .padding(end = 16.dp),
        ) {
            HorizontalDivider(Modifier.width(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Text(
                if (replies != null) {
                    stringResource(R.string.hide_replies)
                } else {
                    pluralStringResource(R.plurals.view_replies, allReplies, allReplies)
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * One comment: photo, name and time, the words, then Reply, with a heart on the right. A double tap likes it too.
 * Deleting and reporting are behind a long press (and the screen reader's actions), as on Instagram.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CommentRow(
    comment: Comment,
    likes: CommentLikes,
    onLike: () -> Unit,
    onUser: (String) -> Unit,
    onReply: (() -> Unit)?,
    onDelete: () -> Unit,
    onApprove: () -> Unit,
    onReport: (() -> Unit)?,
    small: Boolean = false,
) {
    var menu by remember { mutableStateOf(false) }
    val hasMenu = comment.canDelete || onReport != null
    val deleteLabel = stringResource(R.string.delete)
    val reportLabel = stringResource(R.string.report)
    Box {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClickLabel = null,
                    onLongClickLabel = if (hasMenu) stringResource(R.string.comment_options) else null,
                    onLongClick = if (hasMenu) ({ menu = true }) else null,
                    // Like a double tap on a reel, it only ever likes.
                    onDoubleClick = { if (!likes.liked && !comment.needsApproval) onLike() },
                    onClick = {},
                )
                .semantics {
                    customActions = listOfNotNull(
                        CustomAccessibilityAction(deleteLabel) { onDelete(); true }.takeIf { comment.canDelete },
                        onReport?.let { CustomAccessibilityAction(reportLabel) { it(); true } },
                    )
                }
                .padding(start = 16.dp, end = 16.dp, top = 10.dp),
        ) {
            Avatar(
                comment.author.avatarUrl,
                comment.author.name,
                if (small) 26.dp else 34.dp,
                Modifier.clickable { onUser(comment.author.username) },
            )
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        comment.author.username,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { onUser(comment.author.username) },
                    )
                    Text(
                        timeAgo(comment.createdAt),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                if (comment.needsApproval) {
                    Waiting(comment, onUser, onApprove, onDelete)
                } else {
                    UserText(comment.body, comment.mentions, onUser)
                }
                if (onReply != null) {
                    Text(
                        stringResource(R.string.reply),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clickable(onClick = onReply).padding(top = 4.dp, bottom = 8.dp, end = 16.dp),
                    )
                } else {
                    Spacer(Modifier.heightIn(min = 8.dp))
                }
            }
            if (!comment.needsApproval) LikeButton(likes, onLike)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (comment.canDelete) {
                DropdownMenuItem(
                    text = { Text(deleteLabel, color = MaterialTheme.colorScheme.error) },
                    onClick = {
                        menu = false
                        onDelete()
                    },
                )
            }
            onReport?.let { report ->
                DropdownMenuItem(
                    text = { Text(reportLabel) },
                    onClick = {
                        menu = false
                        report()
                    },
                )
            }
        }
    }
}

/** A comment from someone you restricted: only shown when asked for, then approved or deleted. */
@Composable
private fun Waiting(comment: Comment, onUser: (String) -> Unit, onApprove: () -> Unit, onDelete: () -> Unit) {
    var shown by rememberSaveable(comment.id) { mutableStateOf(false) }
    if (shown) UserText(comment.body, comment.mentions, onUser)
    Text(
        stringResource(if (shown) R.string.comment_waiting_note else R.string.comment_waiting),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (shown) {
            WaitingAction(R.string.comment_approve, MaterialTheme.colorScheme.primary, onApprove)
            WaitingAction(R.string.delete, MaterialTheme.colorScheme.error, onDelete)
        } else {
            WaitingAction(R.string.comment_waiting_show, MaterialTheme.colorScheme.primary) { shown = true }
        }
    }
}

@Composable
private fun WaitingAction(@StringRes label: Int, color: Color, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier.heightIn(min = 40.dp).clickable(role = Role.Button, onClick = onClick),
    ) { Text(stringResource(label), color = color, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }
}

/** A small heart with the count under it, at the right of a comment. */
@Composable
private fun LikeButton(likes: CommentLikes, onLike: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = 2.dp)) {
        IconButton(onClick = onLike, modifier = Modifier.size(40.dp)) {
            Icon(
                if (likes.liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                stringResource(if (likes.liked) R.string.unlike_comment else R.string.like_comment),
                tint = if (likes.liked) LikeRed else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
        if (likes.count > 0) {
            Text(
                compactNumber(likes.count),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.offset(y = (-8).dp),
            )
        }
    }
}

private val QUICK_EMOJI = listOf("❤️", "🙌", "🔥", "👏", "😢", "😍", "😮", "😂")

/** Quick emoji, then your photo, the box and Post, as at the foot of Instagram's comments. */
@Composable
internal fun Composer(
    state: ComposerState,
    me: Me?,
    authorName: String?,
    controller: CommentsController,
    focus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        state.error?.let { ErrorMessage(it.text(), Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        // Each gets an equal share of the width, so all of them fit on narrow phones too.
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            QUICK_EMOJI.forEach { emoji ->
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { controller.addEmoji(emoji) },
                ) { Text(emoji, fontSize = 22.sp) }
            }
        }
        state.replyTo?.let { target ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp),
            ) {
                Text(
                    stringResource(R.string.reply_to, target.author.username),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = controller::cancelReply) {
                    Icon(Icons.Filled.Close, stringResource(R.string.cancel_reply))
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, bottom = 8.dp),
        ) {
            me?.let { Avatar(it.photo, it.name, 36.dp) }
            TextField(
                value = state.text,
                onValueChange = controller::onText,
                placeholder = {
                    Text(authorName?.let { stringResource(R.string.add_comment_for, it) } ?: stringResource(R.string.add_comment))
                },
                maxLines = 4,
                shape = RoundedCornerShape(22.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.weight(1f).focusRequester(focus),
            )
            TextButton(onClick = controller::send, enabled = state.canSend) {
                Text(stringResource(R.string.post_comment), fontWeight = FontWeight.Bold)
            }
        }
    }
}
