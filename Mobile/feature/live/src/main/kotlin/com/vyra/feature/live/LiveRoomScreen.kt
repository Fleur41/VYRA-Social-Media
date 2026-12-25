package com.vyra.feature.live

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.Live
import com.vyra.core.data.LiveComment
import com.vyra.core.data.LiveEndReason
import com.vyra.core.data.User
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.VerifiedBadge
import com.vyra.core.designsystem.reason
import com.vyra.core.designsystem.text
import com.vyra.core.ui.PersonRow
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val Scrim = Color.Black.copy(alpha = 0.45f)
private val MEDIA_PERMISSIONS = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)

/**
 * One live, for its host and its viewers: the video fills the screen, with the chat over it.
 * [onReport] gets what to report, its id and whose it is.
 */
@Composable
fun LiveRoomScreen(
    onBack: () -> Unit,
    onUser: (String) -> Unit,
    onViewers: (String) -> Unit,
    onReportLive: (Live) -> Unit,
    onReportComment: (LiveComment) -> Unit,
    viewModel: LiveRoomViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val live = state.live
    var endingAsked by rememberSaveable { mutableStateOf(false) }
    val leave = {
        when {
            state.isHost && state.phase == RoomPhase.ON_AIR -> endingAsked = true
            else -> viewModel.cancelSetup(onBack)
        }
    }
    BackHandler(onBack = leave)
    // The screen stays on while watching or hosting.
    val view = LocalView.current
    // Not while waiting for a planned one, which can be days away.
    val awake = live?.isPlanned != true
    DisposableEffect(view, awake) {
        view.keepScreenOn = awake
        onDispose { view.keepScreenOn = false }
    }
    val snackbar = remember { SnackbarHostState() }
    val errorText = state.error?.text()
    LaunchedEffect(errorText) {
        if (errorText != null && state.phase == RoomPhase.ON_AIR) {
            snackbar.showSnackbar(errorText)
            viewModel.dismissError()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (state.phase == RoomPhase.ON_AIR) {
            val hasVideo by viewModel.media.hasVideo.collectAsStateWithLifecycle()
            viewModel.media.Video(Modifier.fillMaxSize())
            if (!hasVideo) {
                Message(stringResource(if (state.isHost) R.string.starting_camera else R.string.waiting_for_video), Modifier.align(Alignment.Center))
            }
            val media by viewModel.media.state.collectAsStateWithLifecycle()
            if (media == MediaState.RECONNECTING) {
                Message(stringResource(R.string.reconnecting), Modifier.align(Alignment.Center), busy = true)
            }
            // Soft dark edges instead of a box behind each comment, as Instagram keeps a live readable.
            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().height(160.dp)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent))),
            )
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.45f)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f)))),
            )
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            TopRow(state, onClose = leave, onUser = onUser, onViewers = onViewers, onReport = onReportLive, onChat = viewModel::setChat)
            if (state.phase == RoomPhase.ON_AIR && !state.noticeShown && live != null) {
                Notice(live.recordingNotice, viewModel::dismissNotice)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (state.phase) {
                    RoomPhase.LOADING, RoomPhase.CONNECTING -> Message(stringResource(R.string.connecting), Modifier.align(Alignment.Center), busy = true)
                    RoomPhase.READY -> Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.align(Alignment.Center).verticalScroll(rememberScrollState()),
                    ) {
                        HostReady(state, viewModel::connect, Modifier)
                        if (live?.isPlanned == true) Plan(state, viewModel::reschedule) { viewModel.cancelPlan(onBack) }
                    }
                    RoomPhase.NOT_STARTED -> Waiting(state, viewModel::setReminder, Modifier.align(Alignment.Center))
                    RoomPhase.CANCELLED -> Message(stringResource(R.string.live_cancelled), Modifier.align(Alignment.Center))
                    RoomPhase.ENDED -> Ended(live, state.isHost, onBack, Modifier.align(Alignment.Center))
                    RoomPhase.REMOVED -> Message(stringResource(R.string.you_were_removed), Modifier.align(Alignment.Center))
                    RoomPhase.LOST -> Retry(stringResource(R.string.video_stopped), viewModel::connect, Modifier.align(Alignment.Center))
                    RoomPhase.FAILED -> Retry(
                        state.error?.text() ?: stringResource(R.string.video_stopped),
                        if (live == null) viewModel::load else viewModel::connect,
                        Modifier.align(Alignment.Center),
                    )
                    RoomPhase.ON_AIR -> Chat(
                        state,
                        onUser = onUser,
                        onDelete = viewModel::deleteComment,
                        onReport = onReportComment,
                        modifier = Modifier.align(Alignment.BottomStart),
                    )
                }
            }
            if (state.phase == RoomPhase.ON_AIR) {
                BottomRow(state, viewModel, onEnd = { endingAsked = true })
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.Center))
    }
    if (endingAsked) {
        AlertDialog(
            onDismissRequest = { endingAsked = false },
            title = { Text(stringResource(R.string.end_live_question)) },
            text = { Text(stringResource(R.string.end_live_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        endingAsked = false
                        viewModel.end()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.end_live)) }
            },
            dismissButton = { TextButton(onClick = { endingAsked = false }) { Text(stringResource(R.string.keep_going)) } },
        )
    }
}

@Composable
private fun TopRow(
    state: LiveRoomState,
    onClose: () -> Unit,
    onUser: (String) -> Unit,
    onViewers: (String) -> Unit,
    onReport: (Live) -> Unit,
    onChat: (Boolean) -> Unit,
) {
    val live = state.live
    var menu by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(8.dp),
    ) {
        if (live != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f).background(Scrim, RoundedCornerShape(24.dp)).clickable { onUser(live.host.username) }.padding(4.dp, 4.dp, 12.dp, 4.dp),
            ) {
                Avatar(live.host.avatarUrl, live.host.name, 36.dp)
                Column(Modifier.weight(1f, fill = false)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(live.host.username, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        if (live.host.isVerified) VerifiedBadge(Modifier.padding(start = 4.dp))
                    }
                    Text(live.title, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
            }
            if (state.phase == RoomPhase.ON_AIR) {
                LiveBadge()
                val watching = pluralStringResource(R.plurals.watching, live.viewerCount, live.viewerCount)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(Scrim, RoundedCornerShape(4.dp))
                        .then(if (state.isHost) Modifier.clickable { onViewers(live.id) } else Modifier)
                        .semantics { contentDescription = watching }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Icon(Icons.Outlined.Visibility, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Text(" ${live.viewerCount}", color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
            }
            if (state.phase == RoomPhase.ON_AIR) {
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options), tint = Color.White)
                    }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        if (state.isHost) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.who_is_watching)) },
                                onClick = {
                                    menu = false
                                    onViewers(live.id)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(if (live.chatEnabled) R.string.turn_chat_off else R.string.turn_chat_on)) },
                                onClick = {
                                    menu = false
                                    onChat(!live.chatEnabled)
                                },
                            )
                        } else {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.report_live)) },
                                onClick = {
                                    menu = false
                                    onReport(live)
                                },
                            )
                        }
                    }
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }
        IconButton(onClick = onClose, modifier = Modifier.background(Scrim, CircleShape)) {
            Icon(Icons.Filled.Close, stringResource(R.string.close), tint = Color.White)
        }
    }
}

@Composable
private fun Notice(text: String, onDismiss: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).background(Scrim, RoundedCornerShape(12.dp)).padding(start = 12.dp),
    ) {
        Text(text, color = Color.White, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.dismiss), tint = Color.White) }
    }
}

@Composable
private fun Message(text: String, modifier: Modifier = Modifier, busy: Boolean = false) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.padding(32.dp),
    ) {
        if (busy) CircularProgressIndicator(color = Color.White)
        Text(text, color = Color.White, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Retry(text: String, onRetry: () -> Unit, modifier: Modifier) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = modifier.padding(32.dp)) {
        Text(text, color = Color.White, textAlign = TextAlign.Center)
        OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.try_again), color = Color.White) }
    }
}

@Composable
private fun Ended(live: Live?, isHost: Boolean, onBack: () -> Unit, modifier: Modifier) {
    val why = when (live?.endReason) {
        LiveEndReason.MODERATOR -> R.string.ended_by_moderators
        LiveEndReason.TIMEOUT -> R.string.ended_time_limit
        LiveEndReason.NOT_STARTED -> R.string.ended_never_started
        else -> null
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = modifier.padding(32.dp)) {
        Text(stringResource(R.string.live_ended), color = Color.White, style = MaterialTheme.typography.titleLarge)
        why?.let { Text(stringResource(it), color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center) }
        // "At most 0 people" says nothing worth saying.
        if (isHost && live != null && live.endReason == LiveEndReason.HOST && live.peakViewers > 0) {
            Text(pluralStringResource(R.plurals.peak_viewers, live.peakViewers, live.peakViewers), color = Color.White.copy(alpha = 0.8f))
        }
        OutlinedButton(onClick = onBack) { Text(stringResource(R.string.leave_ended_live), color = Color.White) }
    }
}

@Composable
private fun HostReady(state: LiveRoomState, onStart: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    var denied by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        denied = results.values.any { !it }
        if (!denied) onStart()
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp), modifier = modifier.padding(32.dp)) {
        state.live?.takeIf { it.isPlanned }?.scheduledFor?.let {
            Text(
                stringResource(R.string.live_planned_for, startText(it)),
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            Text(stringResource(R.string.live_planned_note), color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center)
        }
        state.live?.let { Text(it.recordingNotice, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center) }
        if (denied) {
            Text(stringResource(R.string.needs_camera), color = Color.White, textAlign = TextAlign.Center)
        }
        Button(
            enabled = !state.changing,
            onClick = {
                val granted = MEDIA_PERMISSIONS.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
                if (granted) onStart() else ask.launch(MEDIA_PERMISSIONS)
            },
            colors = ButtonDefaults.buttonColors(containerColor = LiveRed, contentColor = Color.White),
        ) { Text(stringResource(R.string.go_live_now)) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Chat(
    state: LiveRoomState,
    onUser: (String) -> Unit,
    onDelete: (LiveComment) -> Unit,
    onReport: (LiveComment) -> Unit,
    modifier: Modifier,
) {
    val list = rememberLazyListState()
    LaunchedEffect(state.comments.size) {
        if (state.comments.isNotEmpty()) list.animateScrollToItem(state.comments.lastIndex)
    }
    LazyColumn(
        state = list,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Bottom),
        modifier = modifier.fillMaxWidth(0.8f).heightIn(max = 280.dp).padding(horizontal = 8.dp),
    ) {
        items(state.comments, key = { it.id }) { comment ->
            var menu by remember { mutableStateOf(false) }
            val mine = comment.author.id == state.myId
            Box {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .combinedClickable(onClick = { onUser(comment.author.username) }, onLongClick = { menu = true })
                        .padding(4.dp),
                ) {
                    Avatar(comment.author.avatarUrl, comment.author.name, 28.dp)
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(comment.author.username) }
                            append("  ")
                            append(comment.body)
                        },
                        color = Color.White,
                        // A light shadow keeps the words readable where the picture is bright.
                        style = MaterialTheme.typography.bodyMedium.copy(shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 6f)),
                    )
                }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    if (mine || state.isHost) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.delete_comment)) }, onClick = {
                            menu = false
                            onDelete(comment)
                        })
                    }
                    if (!mine) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.report_live_comment)) }, onClick = {
                            menu = false
                            onReport(comment)
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomRow(state: LiveRoomState, viewModel: LiveRoomViewModel, onEnd: () -> Unit) {
    val live = state.live ?: return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(8.dp),
    ) {
        if (live.chatEnabled) {
            OutlinedTextField(
                state.draft,
                viewModel::onDraft,
                placeholder = { Text(stringResource(R.string.say_something), color = Color.White.copy(alpha = 0.7f)) },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedContainerColor = Scrim,
                    unfocusedContainerColor = Scrim,
                    focusedBorderColor = Color.White.copy(alpha = 0.6f),
                    unfocusedBorderColor = Color.Transparent,
                    cursorColor = Color.White,
                ),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { viewModel.send() }),
                trailingIcon = {
                    IconButton(onClick = viewModel::send, enabled = state.draft.isNotBlank() && !state.sending) {
                        Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.send_comment), tint = Color.White)
                    }
                },
                modifier = Modifier.weight(1f),
            )
        } else {
            Text(
                stringResource(R.string.chat_is_off),
                color = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.weight(1f).background(Scrim, RoundedCornerShape(24.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
        if (state.isHost) {
            IconButton(onClick = viewModel::toggleMicrophone, modifier = Modifier.background(Scrim, CircleShape)) {
                Icon(
                    if (state.microphoneOn) Icons.Filled.Mic else Icons.Filled.MicOff,
                    stringResource(if (state.microphoneOn) R.string.mic_off else R.string.mic_on),
                    tint = Color.White,
                )
            }
            IconButton(onClick = viewModel::switchCamera, modifier = Modifier.background(Scrim, CircleShape)) {
                Icon(Icons.Outlined.Cameraswitch, stringResource(R.string.switch_camera), tint = Color.White)
            }
            Button(
                onClick = onEnd,
                colors = ButtonDefaults.buttonColors(containerColor = LiveRed, contentColor = Color.White),
            ) { Text(stringResource(R.string.end)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveViewersScreen(onBack: () -> Unit, onUser: (String) -> Unit, viewModel: LiveViewersViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val viewers = viewModel.viewers.collectAsLazyPagingItems()
    var removing by remember { mutableStateOf<User?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val errorText = state.error?.text()
    LaunchedEffect(errorText) {
        if (errorText != null) {
            snackbar.showSnackbar(errorText)
            viewModel.dismissError()
        }
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.who_is_watching)) }, navigationIcon = { BackButton(onBack) }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            pagingStatus(viewers) {
                Text(stringResource(R.string.nobody_watching), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
            }
            items(viewers.itemCount, key = viewers.itemKey { it.id }) { index ->
                viewers[index]?.let { user ->
                    PersonRow(user, onClick = { onUser(user.username) }) {
                        TextButton(onClick = { removing = user }, enabled = state.removing == null) { Text(stringResource(R.string.remove)) }
                    }
                }
            }
            pagingFooter(viewers)
        }
    }
    removing?.let { user ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.remove_viewer_question, user.username)) },
            text = { Text(stringResource(R.string.remove_viewer_body)) },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    viewModel.remove(user) {}
                }) { Text(stringResource(R.string.remove)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** The host's planned live, before its time. */
@Composable
private fun Plan(state: LiveRoomState, onReschedule: (Instant) -> Unit, onCancel: () -> Unit) {
    var moving by rememberSaveable { mutableStateOf(false) }
    var cancelling by rememberSaveable { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    state.error?.let { Text(it.reason(), color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp)) }
    OutlinedButton(onClick = { moving = true }, enabled = !state.changing) { Text(stringResource(R.string.live_change_time), color = Color.White) }
    TextButton(onClick = { cancelling = true }, enabled = !state.changing) { Text(stringResource(R.string.live_cancel), color = Color.White) }
    if (moving) {
        val current = state.live?.scheduledFor?.atZone(zone)
        PickWhen(current?.toLocalDate(), current?.toLocalTime(), LocalDate.now(zone), onDismiss = { moving = false }) { date, time ->
            moving = false
            onReschedule(date.atTime(time).atZone(zone).toInstant())
        }
    }
    if (cancelling) {
        AlertDialog(
            onDismissRequest = { cancelling = false },
            title = { Text(stringResource(R.string.live_cancel_question)) },
            text = { Text(stringResource(R.string.live_cancel_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        cancelling = false
                        onCancel()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.live_cancel)) }
            },
            dismissButton = { TextButton(onClick = { cancelling = false }) { Text(stringResource(R.string.live_keep)) } },
        )
    }
}

/** A viewer, before the start. */
@Composable
private fun Waiting(state: LiveRoomState, onRemind: (Boolean) -> Unit, modifier: Modifier) {
    val live = state.live
    val context = LocalContext.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.verticalScroll(rememberScrollState()).padding(32.dp),
    ) {
        Text(
            live?.scheduledFor?.let { stringResource(R.string.live_starts_at, startText(it)) } ?: stringResource(R.string.not_started),
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        if (live?.isPlanned != true) return@Column
        if (live.hasReminder) {
            val off = !NotificationManagerCompat.from(context).areNotificationsEnabled()
            Text(
                stringResource(if (off) R.string.live_reminder_blocked else R.string.live_reminder_note),
                color = Color.White.copy(alpha = 0.8f),
                textAlign = TextAlign.Center,
            )
            OutlinedButton(onClick = { onRemind(false) }, enabled = !state.changing) {
                Text(stringResource(R.string.live_reminder_remove), color = Color.White)
            }
        } else {
            Button(onClick = { onRemind(true) }, enabled = !state.changing) { Text(stringResource(R.string.live_remind_me)) }
        }
        state.error?.let { Text(it.reason(), color = Color.White, textAlign = TextAlign.Center) }
    }
}
