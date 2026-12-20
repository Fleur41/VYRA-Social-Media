package com.vyra.core.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import com.vyra.core.designsystem.VyraIcons
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vyra.core.data.Media
import com.vyra.core.data.OriginalPost
import com.vyra.core.data.Post
import com.vyra.core.data.PostTag
import com.vyra.core.data.User
import com.vyra.core.data.VideoStatus
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.RemoteImage
import com.vyra.core.designsystem.VerifiedBadge

val LikeRed = Color(0xFFF61936)

/** A post or reel you reposted. */
val RepostGreen = Color(0xFF2EBD59)

/** A post in a list or, with every line of its caption, on its own screen ([onOpen] is null there). */
@Composable
fun PostCard(
    post: Post,
    actions: PostActions,
    onUser: (String) -> Unit,
    onComments: () -> Unit,
    onOpen: ((String) -> Unit)?,
    onReport: (Post) -> Unit,
    onSend: (Post) -> Unit,
    onEdit: (Post) -> Unit,
    onInsights: (Post) -> Unit,
    modifier: Modifier = Modifier,
    /** A video in it has played for a second. */
    onPlayed: () -> Unit = {},
) {
    var showTagged by rememberSaveable(post.id) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Header(post, actions, onUser, onReport, onEdit)
        // With a photo or video, the caption explains it underneath, as on Instagram; text alone is the post.
        val textOnly = post.media.isEmpty() && post.original == null
        if (textOnly && post.caption.isNotBlank()) {
            UserText(
                text = post.caption,
                mentions = post.mentions,
                onUser = onUser,
                maxLines = if (onOpen != null) 6 else Int.MAX_VALUE,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (onOpen != null) Modifier.clickable { onOpen(post.id) } else Modifier)
                    .padding(horizontal = 16.dp),
            )
        }
        if (post.media.isNotEmpty()) {
            MediaPager(post.media, post.tags, onUser, onPlayed) { showTagged = true }
        } else if (post.tags.isNotEmpty()) {
            TaggedWith(
                post.tags,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
                padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) { showTagged = true }
        }
        post.original?.let { Original(it, onUser, onOpen) }
        // A repost's numbers are its author's.
        if (post.isOwn && post.original == null) {
            TextButton(onClick = { onInsights(post) }, Modifier.padding(horizontal = 4.dp)) {
                Text(stringResource(R.string.view_insights))
            }
        }
        Buttons(post, actions, onComments, onSend)
        LikedBy(post)
        if (!textOnly && post.caption.isNotBlank()) {
            Caption(
                author = post.author.username,
                text = post.caption,
                mentions = post.mentions,
                onUser = onUser,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                // On the post's own page it's shown whole.
                lines = if (onOpen != null) 2 else Int.MAX_VALUE,
            )
        }
        if (post.commentCount > 0) {
            Text(
                pluralStringResource(R.plurals.view_all_comments, post.commentCount, compactNumber(post.commentCount)),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onComments)
                    .padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }
    }
    if (showTagged && post.tags.isNotEmpty()) TaggedPeopleSheet(post, onUser, onDismiss = { showTagged = false })
}

@Composable
private fun Header(post: Post, actions: PostActions, onUser: (String) -> Unit, onReport: (Post) -> Unit, onEdit: (Post) -> Unit) {
    val separator = stringResource(R.string.separator)
    val details = listOfNotNull(
        timeAgo(post.createdAt),
        post.location.ifBlank { null },
        stringResource(R.string.edited).takeIf { post.isEdited },
        stringResource(R.string.archived).takeIf { post.isArchived },
    ).joinToString(separator)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f).clickable { onUser(post.author.username) },
        ) {
            Avatar(post.author.avatarUrl, post.author.name, 44.dp)
            Column {
                PersonName(post.author)
                Text(
                    details,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        PostMenu(post, actions, onReport, onEdit)
    }
}

@Composable
internal fun PersonName(user: User) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            user.name,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (user.isVerified) VerifiedBadge()
    }
}

/** Edit, archive and delete for your own posts; "Not interested" and report for others. */
@Composable
fun PostMenu(post: Post, actions: PostActions, onReport: (Post) -> Unit, onEdit: (Post) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // A repost is someone else's post: there's nothing of your own in it to change.
            if (post.isOwn && post.original == null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.edit_post)) },
                    onClick = {
                        open = false
                        onEdit(post)
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(if (post.isArchived) R.string.unarchive_post else R.string.archive_post)) },
                    onClick = {
                        open = false
                        actions.toggleArchive(post)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(if (post.isOwn) R.string.delete_post else R.string.not_interested)) },
                onClick = {
                    open = false
                    if (post.isOwn) confirming = true else actions.hide(post)
                },
            )
            if (!post.isOwn) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.report)) },
                    onClick = {
                        open = false
                        onReport(post)
                    },
                )
            }
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.delete_post_question)) },
            text = { Text(stringResource(R.string.delete_post_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        actions.delete(post)
                    },
                ) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun MediaPager(
    media: List<Media>,
    tags: List<PostTag> = emptyList(),
    onUser: (String) -> Unit = {},
    onPlayed: () -> Unit = {},
    onTagged: () -> Unit = {},
) {
    val pager = rememberPagerState { media.size }
    // The first photo sets the height, within limits, so the list doesn't jump while swiping.
    val ratio = media.first().aspectRatio.coerceIn(0.8f, 1.91f)
    Box {
        HorizontalPager(pager, Modifier.fillMaxWidth().aspectRatio(ratio)) { page ->
            val item = media[page]
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
                val description = item.altText.ifBlank { null }
                val videoUrl = item.videoUrl
                when {
                    videoUrl != null -> TapToPlayVideo(videoUrl, item.imageUrl, description, Modifier.fillMaxSize(), onPlayed = onPlayed)
                    item.isVideo -> VideoNotice(item, Modifier.align(Alignment.Center))
                    else -> TaggedPhoto(item, description, tags, onUser)
                }
                // Tags on the whole post show on each of its photos.
                if (tags.any { it.mediaId == null || it.mediaId == item.id }) {
                    IconButton(onClick = onTagged, modifier = Modifier.align(Alignment.BottomStart)) {
                        Box(Modifier.size(28.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape), Alignment.Center) {
                            Icon(Icons.Filled.Person, stringResource(R.string.tagged_people), Modifier.size(16.dp), tint = Color.White)
                        }
                    }
                }
            }
        }
        if (media.size > 1) {
            val position = stringResource(R.string.photo_position, pager.currentPage + 1, media.size)
            Text(
                "${pager.currentPage + 1}/${media.size}",
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .clearAndSetSemantics { contentDescription = position },
            )
        }
    }
}

/** A tap shows the names where they were put, and another hides them. */
@Composable
private fun TaggedPhoto(photo: Media, description: String?, tags: List<PostTag>, onUser: (String) -> Unit) {
    val placed = tags.mapNotNull { tag ->
        val x = tag.x
        val y = tag.y
        if (tag.mediaId == photo.id && x != null && y != null) PlacedTag(tag.user.username, x, y) else null
    }
    if (placed.isEmpty()) {
        RemoteImage(photo.imageUrl, description, Modifier.fillMaxSize())
        return
    }
    var shown by rememberSaveable(photo.id) { mutableStateOf(false) }
    val label = stringResource(if (shown) R.string.tagged_hide else R.string.tagged_show)
    RemoteImage(photo.imageUrl, description, Modifier.fillMaxSize().clickable(onClickLabel = label) { shown = !shown })
    if (shown) PhotoTags(placed, photo.aspectRatio, fills = true, onTag = onUser, modifier = Modifier.fillMaxSize())
}

/** Only the author ever sees this: others get the post once its video is ready. */
@Composable
private fun VideoNotice(media: Media, modifier: Modifier) {
    val failed = media.videoStatus == VideoStatus.FAILED
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .padding(24.dp)
            .background(Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.medium)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Icon(
            if (failed) Icons.Outlined.VideocamOff else Icons.Outlined.HourglassTop,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(18.dp),
        )
        Text(
            when {
                !failed -> stringResource(R.string.video_preparing)
                media.videoError.isNotBlank() -> media.videoError
                else -> stringResource(R.string.video_preparing_failed)
            },
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

/** A repost always shows whose post it was. */
@Composable
private fun Original(original: OriginalPost, onUser: (String) -> Unit, onOpen: ((String) -> Unit)?) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
            .then(if (onOpen != null) Modifier.clickable { onOpen(original.id) } else Modifier)
            .padding(vertical = 12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.clickable { onUser(original.author.username) }.padding(horizontal = 12.dp),
        ) {
            Icon(Icons.Outlined.Repeat, stringResource(R.string.reposted), Modifier.size(18.dp))
            PersonName(original.author)
        }
        if (original.caption.isNotBlank()) Text(original.caption, Modifier.padding(horizontal = 12.dp))
        if (original.media.isNotEmpty()) MediaPager(original.media)
    }
}

@Composable
private fun Buttons(post: Post, actions: PostActions, onComments: () -> Unit, onSend: (Post) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
        CountButton(
            icon = if (post.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            label = stringResource(if (post.isLiked) R.string.unlike else R.string.like),
            count = post.likeCount,
            tint = if (post.isLiked) LikeRed else LocalContentColor.current,
            onClick = { actions.toggleLike(post) },
        )
        if (post.commentsEnabled || post.commentCount > 0) {
            CountButton(VyraIcons.Comment, stringResource(R.string.comments), post.commentCount, onClick = onComments)
        }
        if (post.canRepost || post.isReposted) {
            CountButton(
                icon = VyraIcons.Repost,
                label = stringResource(if (post.isReposted) R.string.undo_repost else R.string.repost),
                count = post.repostCount,
                tint = if (post.isReposted) RepostGreen else LocalContentColor.current,
                onClick = { actions.toggleRepost(post) },
            )
        }
        // Nobody else could open an archived post.
        if (!post.isArchived) {
            CountButton(VyraIcons.Send, stringResource(R.string.send_post), post.shareCount ?: 0, onClick = { onSend(post) })
        }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = { actions.toggleSave(post) }) {
            Icon(
                if (post.isSaved) VyraIcons.Saved else VyraIcons.Save,
                stringResource(if (post.isSaved) R.string.unsave else R.string.save),
                Modifier.size(ActionIconSize),
            )
        }
    }
}

/** An action with its count beside it, like Instagram: nothing is shown while the count is 0. */
@Composable
private fun CountButton(
    icon: ImageVector,
    label: String,
    count: Int,
    tint: Color = LocalContentColor.current,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick, role = Role.Button, onClickLabel = label)
            .padding(horizontal = 8.dp),
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(ActionIconSize))
        if (count > 0) {
            Text(
                compactNumber(count),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

private val ActionIconSize = 26.dp

@Composable
private fun LikedBy(post: Post) {
    val first = post.likedBy.firstOrNull() ?: return
    val others = post.likeCount - 1
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        Avatar(first.avatarUrl, first.name, 22.dp)
        Text(
            if (others > 0) {
                pluralStringResource(R.plurals.liked_by_others, others, first.username, compactNumber(others))
            } else {
                stringResource(R.string.liked_by_one, first.username)
            },
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
