package com.vyra.feature.reels

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import com.vyra.core.data.Sound
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.designsystem.VyraIcons
import com.vyra.core.ui.VideoState
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.MusicNote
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.common.AppError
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
import com.vyra.core.ui.RepostGreen
import com.vyra.core.ui.PlayIcon
import com.vyra.core.ui.R as UiR
import com.vyra.core.ui.ShowErrors
import com.vyra.core.ui.TaggedPeopleSheet
import com.vyra.core.ui.TaggedWith
import com.vyra.core.ui.UserText
import com.vyra.core.ui.VideoFailed
import com.vyra.core.ui.VideoFrame
import com.vyra.core.ui.appError
import com.vyra.core.ui.compactNumber
import com.vyra.core.ui.rememberVideo
import kotlinx.coroutines.delay

/** One reel at a time over the whole screen, always dark. Swipe up for the next one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReelsScreen(
    onCreate: () -> Unit,
    onComments: (String) -> Unit,
    onUser: (String) -> Unit,
    onReport: (Post) -> Unit,
    onSend: (Post) -> Unit,
    onEdit: (Post) -> Unit,
    onInsights: (Post) -> Unit,
    onSimilar: (String) -> Unit,
    onSound: (String) -> Unit,
    viewModel: ReelsViewModel = hiltViewModel(),
) {
    val reels = viewModel.reels.collectAsLazyPagingItems()
    val sheet by viewModel.sheet.collectAsStateWithLifecycle()
    val translations by viewModel.translations.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Android 8 and 9 need permission to save into Downloads.
    var waitingDownload by remember { mutableStateOf<Pair<Post, Boolean>?>(null) }
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val (post, audioOnly) = waitingDownload ?: return@rememberLauncherForActivityResult
        waitingDownload = null
        if (granted) viewModel.download(post, audioOnly) else viewModel.closeSheet()
    }
    val download = { post: Post, audioOnly: Boolean ->
        val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            waitingDownload = post to audioOnly
            storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            viewModel.download(post, audioOnly)
        }
    }
    val followed by viewModel.followed.collectAsStateWithLifecycle()
    val followError by viewModel.followError.collectAsStateWithLifecycle()
    var muted by rememberSaveable { mutableStateOf(false) }
    val pager = rememberPagerState { reels.itemCount }
    val snackbar = remember { SnackbarHostState() }
    LightStatusIcons()

    VyraTheme(dark = true) {
        ShowErrors(viewModel.actions, snackbar)
        val noticeText = notice?.let { noticeText(it) }
        LaunchedEffect(notice) {
            if (noticeText != null) snackbar.showSnackbar(noticeText)
            if (notice != null) viewModel.noticeShown()
        }
        sheet?.let {
            ReelSheet(
                sheet = it,
                translation = translations[it.post.id],
                viewModel = viewModel,
                onDownload = download,
                onSimilar = onSimilar,
                onReport = onReport,
                onSend = onSend,
                onEdit = onEdit,
                onInsights = onInsights,
            )
        }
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
                                    translation = translations[reel.id],
                                    viewModel = viewModel,
                                    onMute = { muted = !muted },
                                    onComments = onComments,
                                    onUser = onUser,
                                    onSend = onSend,
                                    onSound = onSound,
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
    translation: ReelsViewModel.Translation?,
    viewModel: ReelsViewModel,
    onMute: () -> Unit,
    onComments: (String) -> Unit,
    onUser: (String) -> Unit,
    onSend: (Post) -> Unit,
    onSound: (String) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val moreLabel = stringResource(UiR.string.more_options)
    var paused by remember { mutableStateOf(false) }
    // Bumped by each double tap, which plays the heart again.
    var hearts by remember { mutableIntStateOf(0) }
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
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = playLabel,
                        role = Role.Button,
                        onLongClickLabel = moreLabel,
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            viewModel.openSheet(reel)
                        },
                        // Like Instagram, a double tap only ever likes; the heart button also takes it back.
                        onDoubleClick = {
                            hearts++
                            if (!reel.isLiked) viewModel.actions.toggleLike(reel)
                        },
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
            HeartBurst(hearts, Modifier.align(Alignment.Center))
            if (isCurrent) Progress(video, Modifier.align(Alignment.BottomCenter))
        } else {
            // Your own reel, before its video is ready.
            val text = when (media?.videoStatus) {
                VideoStatus.PREPARING -> UiR.string.video_preparing
                VideoStatus.FAILED -> UiR.string.video_preparing_failed
                else -> UiR.string.video_failed
            }
            Text(
                stringResource(text),
                Modifier
                    .fillMaxSize()
                    .combinedClickable(onLongClickLabel = moreLabel, onLongClick = { viewModel.openSheet(reel) }) {}
                    .padding(48.dp)
                    .wrapContentSize(),
            )
        }
        Row(
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
                .padding(start = 16.dp, end = 4.dp, top = 48.dp, bottom = 14.dp),
        ) {
            About(
                reel,
                showFollow,
                translation,
                { viewModel.follow(reel) },
                { viewModel.translate(reel) },
                onUser,
                onSound,
                Modifier.weight(1f).padding(bottom = 8.dp),
            )
            Buttons(reel, muted, viewModel, onMute, onComments, onSend, onSound)
        }
    }
}

@Composable
private fun About(
    reel: Post,
    showFollow: Boolean,
    translation: ReelsViewModel.Translation?,
    onFollow: () -> Unit,
    onTranslation: () -> Unit,
    onUser: (String) -> Unit,
    onSound: (String) -> Unit,
    modifier: Modifier,
) {
    var open by remember(reel.id) { mutableStateOf(false) }
    var showTagged by rememberSaveable(reel.id) { mutableStateOf(false) }
    if (showTagged && reel.tags.isNotEmpty()) TaggedPeopleSheet(reel, onUser, onDismiss = { showTagged = false })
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
                Avatar(reel.author.avatarUrl, reel.author.name, 32.dp)
                Text(
                    reel.author.username,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (reel.author.isVerified) VerifiedBadge()
            }
            if (showFollow) {
                OutlinedButton(
                    onClick = onFollow,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.7f)),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    // Looks small; the touch area is still 48dp.
                    modifier = Modifier.height(32.dp),
                ) {
                    Text(stringResource(R.string.reel_follow), color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        val translated = translation?.text?.takeIf { translation.shown }
        if (reel.caption.isNotBlank()) {
            UserText(
                text = translated ?: reel.caption,
                mentions = if (translated == null) reel.mentions else emptyList(),
                onUser = onUser,
                maxLines = if (open) 12 else 1,
                modifier = Modifier.fillMaxWidth().clickable { open = !open },
            )
        }
        when {
            translation?.loading == true -> Text(
                stringResource(R.string.translating),
                style = MaterialTheme.typography.labelMedium,
                fontStyle = FontStyle.Italic,
            )
            translation?.text != null -> Text(
                // Machine translations can be wrong, so the original is always a tap away.
                stringResource(if (translation.shown) R.string.machine_translation else R.string.show_translation),
                style = MaterialTheme.typography.labelMedium,
                fontStyle = FontStyle.Italic,
                modifier = Modifier.clickable(role = Role.Button, onClick = onTranslation).heightIn(min = 32.dp),
            )
        }
        if (reel.tags.isNotEmpty()) {
            TaggedWith(reel.tags, Color.White, Modifier.heightIn(min = 40.dp)) { showTagged = true }
        }
        reel.sound?.let { sound ->
            val label = stringResource(R.string.open_sound, sound.title)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clickable(role = Role.Button, onClickLabel = label) { onSound(sound.id) }
                    .heightIn(min = 40.dp)
                    .semantics(mergeDescendants = true) {},
            ) {
                Icon(Icons.Outlined.MusicNote, contentDescription = null, modifier = Modifier.size(16.dp))
                // Long titles slide past, as on Instagram, rather than being cut off.
                Text(
                    sound.title,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    modifier = Modifier.widthIn(max = 220.dp).basicMarquee(),
                )
            }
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
    onSend: (Post) -> Unit,
    onSound: (String) -> Unit,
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
                icon = VyraIcons.Comment,
                label = stringResource(UiR.string.comments),
                count = reel.commentCount,
            ) { onComments(reel.id) }
        }
        if (reel.canRepost || reel.isReposted) {
            ReelButton(
                icon = VyraIcons.Repost,
                label = stringResource(if (reel.isReposted) UiR.string.undo_repost else UiR.string.repost),
                tint = if (reel.isReposted) RepostGreen else Color.White,
                count = reel.repostCount,
            ) { viewModel.actions.toggleRepost(reel) }
        }
        ReelButton(icon = VyraIcons.Send, label = stringResource(UiR.string.send_post), count = reel.shareCount) { onSend(reel) }
        ReelButton(
            icon = if (reel.isSaved) VyraIcons.Saved else VyraIcons.Save,
            label = stringResource(if (reel.isSaved) UiR.string.unsave else UiR.string.save),
        ) { viewModel.actions.toggleSave(reel) }
        ReelButton(
            icon = if (muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
            label = stringResource(if (muted) R.string.unmute else R.string.mute),
            onClick = onMute,
        )
        IconButton(onClick = { viewModel.openSheet(reel) }) {
            Icon(Icons.Filled.MoreHoriz, stringResource(UiR.string.more_options))
        }
        reel.sound?.let { sound -> SoundTile(sound) { onSound(sound.id) } }
    }
}

/** The sound's square at the foot of the buttons, with its creator's photo; opens the sound's page. */
@Composable
private fun SoundTile(sound: Sound, onClick: () -> Unit) {
    val label = stringResource(R.string.open_sound, sound.title)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(top = 8.dp)
            .size(48.dp)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(7.dp))
                .border(2.dp, Color.White, RoundedCornerShape(7.dp)),
        ) {
            // Square, unlike the round photos elsewhere: it stands for the sound, not the person.
            sound.creator.avatarUrl?.let { RemoteImage(it, null, Modifier.fillMaxSize()) }
                ?: Box(Modifier.fillMaxSize().background(VyraColors.Action), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.MusicNote, null, Modifier.size(16.dp))
                }
        }
    }
}

/** The big heart a double tap shows: it pops up, then fades. */
@Composable
private fun HeartBurst(taps: Int, modifier: Modifier) {
    val scale = remember { Animatable(0f) }
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(taps) {
        if (taps == 0) return@LaunchedEffect
        alpha.snapTo(1f)
        scale.snapTo(0.4f)
        scale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow))
        delay(350)
        alpha.animateTo(0f, tween(200))
    }
    Icon(
        Icons.Filled.Favorite,
        contentDescription = null,
        tint = Color.White,
        modifier = modifier
            .size(110.dp)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                this.alpha = alpha.value
            },
    )
}

/** A thin line along the bottom showing how far into the reel you are. */
@Composable
private fun Progress(video: VideoState, modifier: Modifier) {
    var progress by remember { mutableFloatStateOf(0f) }
    // The player doesn't report its position, so it's read once a frame while playing.
    LaunchedEffect(video, video.isPlaying) {
        progress = video.progress
        while (video.isPlaying) withFrameMillis { progress = video.progress }
    }
    Box(modifier.fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = 0.25f))) {
        Box(Modifier.fillMaxWidth(progress).height(2.dp).background(Color.White))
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
        IconButton(onClick = onClick) { Icon(icon, label, tint = tint, modifier = Modifier.size(28.dp)) }
        // Like Instagram, a count shows once there is one.
        if (count != null && count > 0) {
            Text(compactNumber(count), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun noticeText(notice: ReelsViewModel.Notice): String? = when (notice) {
    is ReelsViewModel.Notice.Downloading -> if (notice.audioOnly) {
        stringResource(R.string.downloading_sound)
    } else {
        pluralStringResource(R.plurals.downloading_files, notice.files, notice.files)
    }
    ReelsViewModel.Notice.LinkCopied -> if (systemConfirmsCopy) null else stringResource(R.string.link_copied)
    is ReelsViewModel.Notice.Failed -> when ((notice.error as? AppError.Api)?.status) {
        403 -> stringResource(R.string.download_not_allowed)
        503 -> stringResource(R.string.translation_unavailable)
        else -> notice.error.text()
    }
}
