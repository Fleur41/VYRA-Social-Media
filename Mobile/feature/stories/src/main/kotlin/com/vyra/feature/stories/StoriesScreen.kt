package com.vyra.feature.stories

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.background
import com.vyra.core.ui.shortTime
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.vyra.core.data.Highlight
import com.vyra.core.data.Story
import com.vyra.core.data.StoryRepository
import com.vyra.core.data.StoryViewer
import com.vyra.core.data.VideoStatus
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.VyraTheme
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LightStatusIcons
import com.vyra.core.ui.PersonRow
import com.vyra.core.ui.RetryRow
import com.vyra.core.ui.VideoFailed
import com.vyra.core.ui.VideoFrame
import com.vyra.core.ui.compactNumber
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import com.vyra.core.ui.rememberVideo
import kotlinx.coroutines.flow.Flow
import java.util.UUID
import kotlin.math.abs
import com.vyra.core.ui.R as UiR

private const val PHOTO_MILLIS = 5_000f
private const val MAX_REPLY = 1000
private val CLOSE_FRIENDS_GREEN = Color(0xFF4CD97B)
private val LIKED_RED = Color(0xFFFF3040)
private val BAR_HEIGHT = 64.dp

/** Stories over the whole screen, always dark: tap for the next one, hold to pause, swipe for the next person. */
@Composable
fun StoriesScreen(
    onClose: () -> Unit,
    onUser: (String) -> Unit,
    onReport: (Story) -> Unit,
    onNewHighlight: (String) -> Unit,
    viewModel: StoriesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LightStatusIcons()
    LaunchedEffect(state.finished) { if (state.finished) onClose() }

    VyraTheme(dark = true) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            val replied = stringResource(R.string.reply_sent)
            LaunchedEffect(state.replies) { if (state.replies > 0) snackbar.showSnackbar(replied) }
            val added = state.addedTo?.let { stringResource(R.string.added_to_highlight, it) }
            LaunchedEffect(added) {
                if (added != null) {
                    snackbar.showSnackbar(added)
                    viewModel.addedShown()
                }
            }
            val message = state.actionError?.text()
            LaunchedEffect(message) {
                if (message != null) {
                    snackbar.showSnackbar(message)
                    viewModel.errorShown()
                }
            }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                val story = state.story
                val error = state.loadError
                when {
                    story != null -> key(story.id, state.restarts) {
                        StoryPage(story, state, viewModel, onClose, onUser, onReport, onNewHighlight)
                    }
                    error != null -> RetryRow(error, viewModel::retry, Modifier.align(Alignment.Center))
                    else -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
                }
                if (story == null) {
                    CloseButton(onClose, Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(8.dp))
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).safeDrawingPadding())
            }
        }
    }
}

@Composable
private fun StoryPage(
    story: Story,
    state: StoriesState,
    viewModel: StoriesViewModel,
    onClose: () -> Unit,
    onUser: (String) -> Unit,
    onReport: (Story) -> Unit,
    onNewHighlight: (String) -> Unit,
) {
    var held by remember { mutableStateOf(false) }
    var choosingHighlight by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    var viewers by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var writing by remember { mutableStateOf(false) }
    val paused = held || menu || confirming || viewers || writing || state.replying || choosingHighlight
    val inHighlight = state.highlight != null
    val focus = LocalFocusManager.current

    // As on Instagram: the story in a card with rounded corners, and what you can do with it on black below. The
    // keyboard covers the story rather than squeezing it.
    val barHeight = if (inHighlight || (!story.isOwn && !story.allowReplies && !story.allowReactions)) 16.dp else BAR_HEIGHT
    Box(Modifier.fillMaxSize().keepScreenOn().statusBarsPadding().navigationBarsPadding()) {
        Box(Modifier.fillMaxSize().padding(bottom = barHeight).clip(RoundedCornerShape(12.dp))) {
            val onProgress = { value: Float -> progress = value }
            val picture = Modifier
                .fillMaxSize()
                .storyGestures(viewModel, onClose) { held = it }
                .storyDescription(story, viewModel)
            val url = story.mediaUrl
            when {
                story.videoStatus != VideoStatus.READY || url == null -> NotReady(story, picture)
                story.isVideo -> StoryVideo(url, paused, onProgress, { viewModel.shown(story) }, viewModel::next, picture)
                else -> StoryPhoto(url, paused, onProgress, { viewModel.shown(story) }, viewModel::next, picture)
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent)))
                    .padding(start = 8.dp, end = 0.dp, top = 8.dp, bottom = 16.dp),
            ) {
                ProgressBars(state.stories.size, state.index) { progress }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
                    Author(story, Modifier.weight(1f)) { onUser(story.author.username) }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Filled.MoreHoriz, stringResource(UiR.string.more_options))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            when {
                                                !story.isOwn -> UiR.string.report
                                                inHighlight -> R.string.remove_from_highlight
                                                else -> R.string.delete_story
                                            },
                                        ),
                                    )
                                },
                                onClick = {
                                    menu = false
                                    when {
                                        !story.isOwn -> onReport(story)
                                        inHighlight -> viewModel.removeFromHighlight(story)
                                        else -> confirming = true
                                    }
                                },
                            )
                        }
                    }
                    CloseButton(onClose)
                }
            }
            if (story.caption.isNotBlank()) Caption(story.caption, Modifier.align(Alignment.BottomCenter))
            if (writing && !story.isOwn && story.allowReactions && !inHighlight) {
                QuickReactions(Modifier.matchParentSize(), onDismiss = { focus.clearFocus() }) { emoji ->
                    if (story.reaction != emoji) viewModel.react(story, emoji)
                    focus.clearFocus()
                }
            }
        }
        val bar = Modifier.align(Alignment.BottomCenter).imePadding().background(Color.Black).heightIn(min = barHeight)
        when {
            inHighlight -> Unit
            story.isOwn -> OwnStoryBar(
                modifier = bar,
                story = story,
                onViewers = { viewers = true },
                onHighlight = {
                    choosingHighlight = true
                    viewModel.loadMyHighlights()
                },
            )
            story.allowReplies || story.allowReactions -> ReplyBar(story, state, viewModel, bar) { writing = it }
            else -> Unit
        }
    }
    if (choosingHighlight) {
        HighlightChooser(
            highlights = state.myHighlights,
            onChoose = { viewModel.addToHighlight(story, it) },
            onNew = { onNewHighlight(story.id) },
            onDismiss = { choosingHighlight = false },
        )
    }
    if (viewers) {
        val list = remember(story.id) { viewModel.viewers(story) }
        Viewers(list, onUser) { viewers = false }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.delete_story_question)) },
            text = { Text(stringResource(UiR.string.delete_post_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        viewModel.delete(story)
                    },
                ) { Text(stringResource(UiR.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text(stringResource(UiR.string.cancel)) }
            },
        )
    }
}

/** Centred on the picture, over a shade, the way it was written in New story. */
@Composable
private fun Caption(caption: String, modifier: Modifier) {
    Text(
        caption,
        maxLines = 6,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.Medium,
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
            .padding(start = 16.dp, end = 16.dp, top = 32.dp, bottom = 16.dp),
    )
}

@Composable
private fun Modifier.storyGestures(viewModel: StoriesViewModel, onClose: () -> Unit, onHold: (Boolean) -> Unit): Modifier =
    this
        .pointerInput(viewModel) {
            detectTapGestures(
                onPress = {
                    onHold(true)
                    tryAwaitRelease()
                    onHold(false)
                },
                // Without this, letting go after a pause would count as a tap.
                onLongPress = {},
                onTap = { if (it.x < size.width / 3) viewModel.previous() else viewModel.next() },
            )
        }
        .pointerInput(viewModel) {
            var moved = Offset.Zero
            detectDragGestures(
                onDragStart = { moved = Offset.Zero },
                onDrag = { _, change -> moved += change },
                onDragEnd = {
                    val enough = 64.dp.toPx()
                    when {
                        abs(moved.x) > abs(moved.y) && moved.x < -enough -> viewModel.nextPerson()
                        abs(moved.x) > abs(moved.y) && moved.x > enough -> viewModel.previousPerson()
                        moved.y > enough && moved.y > abs(moved.x) -> onClose()
                    }
                },
            )
        }

/** What the gestures do, for people who use a screen reader. */
@Composable
private fun Modifier.storyDescription(story: Story, viewModel: StoriesViewModel): Modifier {
    val kind = stringResource(if (story.isVideo) R.string.story_video else R.string.story_photo, story.author.username)
    val next = stringResource(R.string.next_story)
    val previous = stringResource(R.string.previous_story)
    return semantics {
        contentDescription = story.altText.ifBlank { kind }
        onClick(next) {
            viewModel.next()
            true
        }
        customActions = listOf(
            CustomAccessibilityAction(previous) {
                viewModel.previous()
                true
            },
        )
    }
}

@Composable
private fun StoryPhoto(
    url: String,
    paused: Boolean,
    onProgress: (Float) -> Unit,
    onShown: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier,
) {
    var loaded by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    // A screen reader needs longer than five seconds, so there the person decides when to go on.
    val waits = remember {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        manager.isTouchExplorationEnabled
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        key(attempt) {
            AsyncImage(
                // Signed links change; the cache ignores the signature, as RemoteImage does.
                model = ImageRequest.Builder(context)
                    .data(url)
                    .memoryCacheKey(url.substringBefore('?'))
                    .diskCacheKey(url.substringBefore('?'))
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onSuccess = {
                    loaded = true
                    onShown()
                },
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
        when {
            failed -> TextButton(
                onClick = {
                    failed = false
                    attempt++
                },
            ) { Text(stringResource(R.string.story_failed), color = Color.White) }
            !loaded -> CircularProgressIndicator(color = Color.White)
        }
    }
    var elapsed by remember { mutableFloatStateOf(0f) }
    EachFrame(running = loaded && !paused && !waits) { millis ->
        elapsed += millis
        onProgress((elapsed / PHOTO_MILLIS).coerceAtMost(1f))
        (elapsed < PHOTO_MILLIS).also { if (!it) onEnd() }
    }
}

@Composable
private fun StoryVideo(
    url: String,
    paused: Boolean,
    onProgress: (Float) -> Unit,
    onShown: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier,
) {
    var interrupted by remember { mutableStateOf(false) }
    // Holding and letting go also starts it again after a call.
    LaunchedEffect(paused) { if (paused) interrupted = false }
    val video = rememberVideo(
        url = url,
        playing = !paused && !interrupted,
        onInterrupted = { interrupted = true },
        onEnded = onEnd,
    )
    LaunchedEffect(video.isPlaying) { if (video.isPlaying) onShown() }
    Box(modifier, contentAlignment = Alignment.Center) {
        VideoFrame(video, Modifier.fillMaxSize())
        when {
            video.hasFailed -> VideoFailed(video::retry)
            video.isLoading -> CircularProgressIndicator(color = Color.White)
        }
    }
    EachFrame(running = video.isPlaying) {
        onProgress(video.progress)
        true
    }
}

/**
 * Calls [onFrame] with the milliseconds since the last one until it returns false. Not an animation:
 * those end at once on phones where animations are turned off, and every story would flash by.
 */
@Composable
private fun EachFrame(running: Boolean, onFrame: (Float) -> Boolean) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current by rememberUpdatedState(onFrame)
    LaunchedEffect(running, lifecycle) {
        if (!running) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = withFrameMillis { it }
            do {
                val now = withFrameMillis { it }
                val more = current((now - last).toFloat())
                last = now
            } while (more)
        }
    }
}

/** Your own video while the server works on it, or when that failed. */
@Composable
private fun NotReady(story: Story, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(
            stringResource(
                if (story.videoStatus == VideoStatus.FAILED) UiR.string.video_preparing_failed else UiR.string.video_preparing,
            ),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(32.dp),
        )
    }
}

@Composable
private fun ProgressBars(count: Int, index: Int, progress: () -> Float) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth().padding(end = 8.dp)) {
        repeat(count) { bar ->
            Box(
                Modifier
                    .weight(1f)
                    .height(2.dp)
                    .clip(CircleShape)
                    .drawBehind {
                        drawRect(Color.White.copy(alpha = 0.35f))
                        val filled = if (bar < index) 1f else if (bar == index) progress() else 0f
                        drawRoundRect(Color.White, size = Size(size.width * filled, size.height), cornerRadius = CornerRadius.Zero)
                    },
            )
        }
    }
}

@Composable
private fun Author(story: Story, modifier: Modifier, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp),
    ) {
        Avatar(story.author.avatarUrl, story.author.name, 32.dp)
        Text(
            story.author.username,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Text(shortTime(story.createdAt), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.7f))
        if (story.forCloseFriends) {
            Box(Modifier.size(18.dp).background(CLOSE_FRIENDS_GREEN, CircleShape), Alignment.Center) {
                Icon(Icons.Filled.Star, stringResource(R.string.close_friends_story), tint = Color.White, modifier = Modifier.size(12.dp))
            }
        }
    }
}

@Composable
private fun CloseButton(onClose: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClose, modifier = modifier) {
        Icon(Icons.Filled.Close, stringResource(R.string.close_stories), tint = Color.White)
    }
}

/** Instagram's quick reactions: they come up over the story while you write a reply. */
@Composable
private fun QuickReactions(modifier: Modifier, onDismiss: () -> Unit, onReact: (String) -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.6f))
            // A tap beside the emoji closes the keyboard; it mustn't reach the story and move on.
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .imePadding()
            .padding(24.dp),
    ) {
        Text(stringResource(R.string.quick_reactions), style = MaterialTheme.typography.titleMedium)
        StoryRepository.REACTIONS.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                row.forEach { emoji ->
                    val label = stringResource(R.string.react_with, emoji)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) { onReact(emoji) }
                            .semantics { contentDescription = label },
                    ) { Text(emoji, fontSize = 44.sp) }
                }
            }
        }
    }
}

/** Someone else's story: a reply that goes to their chats, and a heart, or the reaction you chose. */
@Composable
private fun ReplyBar(
    story: Story,
    state: StoriesState,
    viewModel: StoriesViewModel,
    modifier: Modifier,
    onWriting: (Boolean) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    val clientId = remember(text) { UUID.randomUUID().toString() }
    val focus = LocalFocusManager.current
    var sent by remember { mutableIntStateOf(state.replies) }
    LaunchedEffect(state.replies) {
        if (state.replies != sent) {
            sent = state.replies
            text = ""
            focus.clearFocus()
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
    ) {
        if (story.allowReplies) {
            BasicTextField(
                value = text,
                onValueChange = { text = it.take(MAX_REPLY) },
                enabled = !state.replying,
                maxLines = 4,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (text.isEmpty()) {
                            Text(
                                stringResource(R.string.reply_to_story, story.author.username),
                                color = Color.White.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        field()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .onFocusChanged { onWriting(it.isFocused) },
            )
        } else {
            Box(Modifier.weight(1f))
        }
        when {
            text.isNotBlank() -> TextButton(onClick = { viewModel.reply(story, text, clientId) }, enabled = !state.replying) {
                Text(stringResource(R.string.send), color = Color.White, fontWeight = FontWeight.SemiBold)
            }
            story.allowReactions -> ReactionButton(story.reaction) { viewModel.react(story, it) }
        }
    }
}

/** An empty heart; tapping it reacts with ❤️, and tapping what you chose takes it back. */
@Composable
private fun ReactionButton(reaction: String?, onReact: (String) -> Unit) {
    val heart = StoryRepository.REACTIONS.first()
    val label = stringResource(if (reaction == null) R.string.react_with else R.string.remove_reaction, heart)
    IconButton(onClick = { onReact(reaction ?: heart) }, modifier = Modifier.semantics { contentDescription = label }) {
        when (reaction) {
            null -> Icon(Icons.Outlined.FavoriteBorder, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
            heart -> Icon(Icons.Filled.Favorite, contentDescription = null, tint = LIKED_RED, modifier = Modifier.size(28.dp))
            else -> Text(reaction, fontSize = 26.sp)
        }
    }
}

/** Your own story: who saw it, and adding it to a highlight. */
@Composable
private fun OwnStoryBar(modifier: Modifier, story: Story, onViewers: () -> Unit, onHighlight: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        BarAction(
            Icons.Outlined.Visibility,
            pluralStringResource(R.plurals.story_views, story.viewCount, compactNumber(story.viewCount)),
            onViewers,
        )
        Box(Modifier.weight(1f))
        BarAction(Icons.Outlined.AddCircleOutline, stringResource(R.string.highlight_short), onHighlight)
    }
}

@Composable
private fun BarAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Viewers(list: Flow<PagingData<StoryViewer>>, onUser: (String) -> Unit, onDismiss: () -> Unit) {
    val people = list.collectAsLazyPagingItems()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(min = 200.dp)) {
            item(key = "title") {
                Text(
                    stringResource(R.string.viewers),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            pagingStatus(people) {
                Text(
                    stringResource(R.string.no_viewers),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            items(people.itemCount) { index ->
                people[index]?.let { viewer ->
                    PersonRow(viewer.user, onClick = { onUser(viewer.user.username) }) {
                        viewer.reaction?.let { Text(it, fontSize = 24.sp) }
                    }
                }
            }
            pagingFooter(people)
        }
    }
}

/** Your highlights, to add the story to one, or a new one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HighlightChooser(
    highlights: List<Highlight>?,
    onChoose: (Highlight) -> Unit,
    onNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(min = 200.dp).navigationBarsPadding()) {
            item(key = "title") {
                Text(
                    stringResource(R.string.add_to_highlight),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            item(key = "new") {
                HighlightRow(null, stringResource(R.string.new_highlight)) {
                    onDismiss()
                    onNew()
                }
            }
            if (highlights == null) {
                item(key = "loading") { CircularProgressIndicator(Modifier.padding(16.dp)) }
            } else {
                items(highlights, key = { it.id }) { highlight ->
                    HighlightRow(highlight, highlight.title) {
                        onDismiss()
                        onChoose(highlight)
                    }
                }
            }
        }
    }
}

@Composable
private fun HighlightRow(highlight: Highlight?, title: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        if (highlight == null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(48.dp).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
            ) { Icon(Icons.Filled.Add, contentDescription = null) }
        } else {
            Avatar(highlight.coverUrl, highlight.title, 48.dp)
        }
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
