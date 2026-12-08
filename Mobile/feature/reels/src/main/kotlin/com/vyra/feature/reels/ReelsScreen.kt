package com.vyra.feature.reels

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.Post
import com.vyra.core.data.VideoStatus
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.RemoteImage
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VerifiedBadge
import com.vyra.core.designsystem.VyraTheme
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LightStatusIcons
import com.vyra.core.ui.LikeRed
import com.vyra.core.ui.PlayIcon
import com.vyra.core.ui.PostMenu
import com.vyra.core.ui.ShowErrors
import com.vyra.core.ui.UserText
import com.vyra.core.ui.VideoFailed
import com.vyra.core.ui.VideoFrame
import com.vyra.core.ui.appError
import com.vyra.core.ui.compactNumber
import com.vyra.core.ui.rememberVideo
import kotlinx.coroutines.delay
import com.vyra.core.ui.R as UiR

/** One reel at a time over the whole screen, always dark. Swipe up for the next one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReelsScreen(
    onCreate: () -> Unit,
    onComments: (String) -> Unit,
    onUser: (String) -> Unit,
    onReport: (Post) -> Unit,
    onSend: (Post) -> Unit,
    viewModel: ReelsViewModel = hiltViewModel(),
) {
    val reels = viewModel.reels.collectAsLazyPagingItems()
    val followed by viewModel.followed.collectAsStateWithLifecycle()
    val followError by viewModel.followError.collectAsStateWithLifecycle()
    var muted by rememberSaveable { mutableStateOf(false) }
    val pager = rememberPagerState { reels.itemCount }
    val snackbar = remember { SnackbarHostState() }
    LightStatusIcons()

    VyraTheme(dark = true) {
        ShowErrors(viewModel.actions, snackbar)
        val message = followError?.text()
        LaunchedEffect(message) {
            if (message != null) {
                snackbar.showSnackbar(message)
                viewModel.followErrorShown()
            }
        }
        // With reels from before on screen, a failed refresh would otherwise go unnoticed.
        val refreshError = reels.loadState.refresh.appError.takeIf { reels.itemCount > 0 }?.text()
        LaunchedEffect(refreshError) { if (refreshError != null) snackbar.showSnackbar(refreshError) }
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                val refresh = reels.loadState.refresh
                PullToRefreshBox(
                    isRefreshing = refresh is LoadState.Loading && reels.itemCount > 0,
                    onRefresh = reels::refresh,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    val error = refresh.appError
                    when {
                        reels.itemCount > 0 -> VerticalPager(
                            state = pager,
                            // The next one gets ready while this one plays.
                            beyondViewportPageCount = 1,
                            key = reels.itemKey { it.id },
                            modifier = Modifier.fillMaxSize(),
                        ) { index ->
                            reels[index]?.let { reel ->
                                Reel(
                                    reel = reel,
                                    isCurrent = pager.settledPage == index,
                                    muted = muted,
                                    showFollow = !reel.isOwn && !reel.followsAuthor && reel.author.id !in followed,
                                    viewModel = viewModel,
                                    onMute = { muted = !muted },
                                    onComments = onComments,
                                    onUser = onUser,
                                    onReport = onReport,
                                    onSend = onSend,
                                )
                            }
                        }
                        error != null ->
                            ScreenMessage(stringResource(R.string.reels_failed), error.text(), onRetry = reels::retry)
                        refresh is LoadState.NotLoading && reels.loadState.append.endOfPaginationReached -> ScreenMessage(
                            stringResource(R.string.no_reels_title),
                            stringResource(R.string.no_reels_body),
                            Modifier.verticalScroll(rememberScrollState()),
                        )
                        else -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent)))
                        .statusBarsPadding()
                        .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 16.dp),
                ) {
                    Text(
                        stringResource(R.string.reels),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    IconButton(onClick = onCreate) {
                        Icon(Icons.Outlined.PhotoCamera, stringResource(R.string.create_reel))
                    }
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

@Composable
private fun Reel(
    reel: Post,
    isCurrent: Boolean,
    muted: Boolean,
    showFollow: Boolean,
    viewModel: ReelsViewModel,
    onMute: () -> Unit,
    onComments: (String) -> Unit,
    onUser: (String) -> Unit,
    onReport: (Post) -> Unit,
    onSend: (Post) -> Unit,
) {
    var paused by remember { mutableStateOf(false) }
    // Coming back to a reel plays it again.
    LaunchedEffect(isCurrent) { if (!isCurrent) paused = false }
    val media = reel.media.firstOrNull()
    Box(Modifier.fillMaxSize()) {
        val url = media?.videoUrl
        if (url != null) {
            val video = rememberVideo(
                url = url,
                playing = isCurrent && !paused,
                loop = true,
                muted = muted,
                onInterrupted = { paused = true },
            )
            LaunchedEffect(isCurrent) { if (!isCurrent) video.restart() }
            LaunchedEffect(video.isPlaying) {
                if (video.isPlaying) {
                    delay(1_000)
                    viewModel.viewed(reel)
                }
            }
            // Upright videos fill the screen; wide ones would lose too much at the sides.
            val scale = if (media.aspectRatio < 0.7f) ContentScale.Crop else ContentScale.Fit
            val playLabel = stringResource(if (paused) UiR.string.play_video else UiR.string.pause_video)
            val description = media.altText.ifBlank { stringResource(R.string.reel_by, reel.author.username) }
            VideoFrame(
                video = video,
                contentScale = scale,
                poster = { RemoteImage(media.imageUrl, null, Modifier.fillMaxSize(), scale) },
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = playLabel,
                        role = Role.Button,
                    ) { paused = !paused }
                    .semantics { contentDescription = description },
            )
            when {
                video.hasFailed ->
                    VideoFailed({ viewModel.reload(reel, video::retry) }, Modifier.align(Alignment.Center))
                paused -> PlayIcon(Modifier.align(Alignment.Center))
                isCurrent && video.isLoading ->
                    CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
            }
        } else {
            // Your own reel, before its video is ready.
            val text = when (media?.videoStatus) {
                VideoStatus.PREPARING -> UiR.string.video_preparing
                VideoStatus.FAILED -> UiR.string.video_preparing_failed
                else -> UiR.string.video_failed
            }
            Text(stringResource(text), Modifier.align(Alignment.Center).padding(48.dp))
        }
        Row(
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
                .padding(start = 16.dp, end = 4.dp, top = 48.dp, bottom = 12.dp),
        ) {
            About(reel, showFollow, { viewModel.follow(reel) }, onUser, Modifier.weight(1f).padding(bottom = 8.dp))
            Buttons(reel, muted, viewModel, onMute, onComments, onReport, onSend)
        }
    }
}

@Composable
private fun About(
    reel: Post,
    showFollow: Boolean,
    onFollow: () -> Unit,
    onUser: (String) -> Unit,
    modifier: Modifier,
) {
    var open by remember(reel.id) { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clickable(role = Role.Button) { onUser(reel.author.username) }
                    .heightIn(min = 48.dp),
            ) {
                Avatar(reel.author.avatarUrl, reel.author.name, 36.dp)
                Text(
                    "@${reel.author.username}",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (reel.author.isVerified) VerifiedBadge()
            }
            if (showFollow) {
                OutlinedButton(onClick = onFollow) { Text(stringResource(R.string.reel_follow), color = Color.White) }
            }
        }
        if (reel.caption.isNotBlank()) {
            UserText(
                text = reel.caption,
                mentions = reel.mentions,
                onUser = onUser,
                maxLines = if (open) 12 else 2,
                modifier = Modifier.fillMaxWidth().clickable { open = !open },
            )
        }
    }
}

@Composable
private fun Buttons(
    reel: Post,
    muted: Boolean,
    viewModel: ReelsViewModel,
    onMute: () -> Unit,
    onComments: (String) -> Unit,
    onReport: (Post) -> Unit,
    onSend: (Post) -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        ReelButton(
            icon = if (reel.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            label = stringResource(if (reel.isLiked) UiR.string.unlike else UiR.string.like),
            tint = if (reel.isLiked) LikeRed else Color.White,
            count = reel.likeCount,
        ) { viewModel.actions.toggleLike(reel) }
        if (reel.commentsEnabled || reel.commentCount > 0) {
            ReelButton(
                icon = Icons.Outlined.ChatBubbleOutline,
                label = stringResource(UiR.string.comments),
                count = reel.commentCount,
            ) { onComments(reel.id) }
        }
        ReelButton(icon = Icons.AutoMirrored.Outlined.Send, label = stringResource(UiR.string.send_post)) { onSend(reel) }
        ReelButton(
            icon = if (reel.isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
            label = stringResource(if (reel.isSaved) UiR.string.unsave else UiR.string.save),
        ) { viewModel.actions.toggleSave(reel) }
        ReelButton(
            icon = if (muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
            label = stringResource(if (muted) R.string.unmute else R.string.mute),
            onClick = onMute,
        )
        PostMenu(reel, viewModel.actions, onReport)
    }
}

@Composable
private fun ReelButton(
    icon: ImageVector,
    label: String,
    tint: Color = Color.White,
    count: Int? = null,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 4.dp)) {
        IconButton(onClick = onClick) { Icon(icon, label, tint = tint) }
        if (count != null) Text(compactNumber(count), style = MaterialTheme.typography.labelMedium)
    }
}
