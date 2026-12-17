package com.vyra.feature.calls

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.data.CallPerson
import com.vyra.core.data.CallerState
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.RemoteImage
import com.vyra.core.designsystem.VyraColors
import kotlinx.coroutines.delay

private val Backdrop = Color(0xFF0E0B16)
private val HangUpRed = Color(0xFFE5484D)
private val AnswerGreen = Color(0xFF30A46C)

@Composable
fun CallScreen(onBack: () -> Unit, viewModel: CallViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val phase = state.phase
    val context = LocalContext.current
    var micRefused by rememberSaveable { mutableStateOf(false) }

    fun allowed(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    val needed = if (state.isVideo) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA) else arrayOf(Manifest.permission.RECORD_AUDIO)
    var answering by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val mic = results[Manifest.permission.RECORD_AUDIO] ?: allowed(Manifest.permission.RECORD_AUDIO)
        val camera = allowed(Manifest.permission.CAMERA)
        when {
            !mic -> micRefused = true
            answering -> viewModel.answer(camera)
            else -> viewModel.begin(camera)
        }
    }
    fun withPermissions(answer: Boolean) {
        answering = answer
        if (needed.all(::allowed)) {
            val camera = allowed(Manifest.permission.CAMERA)
            if (answer) viewModel.answer(camera) else viewModel.begin(camera)
        } else {
            ask.launch(needed)
        }
    }

    // A new call starts as soon as the screen opens.
    LaunchedEffect(Unit) { if (phase == CallPhase.STARTING && state.call == null && !state.answerNow) withPermissions(answer = false) }
    // "Answer" in the notification.
    LaunchedEffect(phase, state.answerNow) { if (phase == CallPhase.RINGING && state.answerNow) withPermissions(answer = true) }
    LaunchedEffect(phase) {
        if (phase == CallPhase.ENDED) {
            delay(ENDED_SHOWN_MS)
            onBack()
        }
    }
    val activity = LocalActivity.current
    BackHandler(enabled = phase != CallPhase.ENDED) {
        when (phase) {
            CallPhase.RINGING -> viewModel.decline()
            CallPhase.STARTING -> viewModel.hangUp()
            // Like a phone call: it goes on, with a notification to come back.
            else -> activity?.moveTaskToBack(true)
        }
    }
    KeepScreenOn()
    ShowOverLockScreen()

    Box(Modifier.fillMaxSize().background(Backdrop)) {
        val joined = state.others.filter { it.state == CallerState.JOINED }
        val showVideo = state.isVideo && phase != CallPhase.ENDED && phase != CallPhase.RINGING
        // Instagram fills a call without video with the other person's photo, blurred.
        if (!(showVideo && (joined.isNotEmpty() || state.cameraOn))) {
            PhotoBackdrop(state.present.ifEmpty { state.others }.firstOrNull()?.user?.avatarUrl)
        }
        if (showVideo && joined.isNotEmpty() && phase != CallPhase.CALLING) {
            Tiles(joined, state, viewModel, Modifier.fillMaxSize())
        } else if (showVideo && state.cameraOn) {
            // Before anyone answers, the caller sees themself.
            viewModel.Video(null, Modifier.fillMaxSize())
        }
        if (showVideo && (joined.isNotEmpty() || state.cameraOn)) {
            // Keeps the names and buttons readable over a bright picture.
            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().height(220.dp)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent))),
            )
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(200.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f)))),
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
        ) {
            val overVideo = showVideo && (joined.isNotEmpty() || state.cameraOn)
            Header(state, phase, compact = overVideo, Modifier.padding(top = if (overVideo) 8.dp else 64.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (showVideo && joined.isNotEmpty() && phase != CallPhase.CALLING && state.cameraOn) {
                    viewModel.Video(
                        null,
                        Modifier.align(Alignment.TopEnd).padding(top = 16.dp).size(width = 108.dp, height = 156.dp)
                            .clip(RoundedCornerShape(12.dp)),
                    )
                }
            }
            when {
                micRefused -> Refused(viewModel::hangUp)
                phase == CallPhase.RINGING -> Incoming(state.isVideo, state.busy, { viewModel.decline() }) { withPermissions(answer = true) }
                phase != CallPhase.ENDED -> Controls(state, viewModel)
            }
        }
    }
}

@Composable
private fun Header(state: CallState, phase: CallPhase, compact: Boolean, modifier: Modifier) {
    val people = state.present.ifEmpty { state.others }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = modifier) {
        if (!compact) {
            val first = people.firstOrNull()?.user
            if (first != null) Avatar(first.avatarUrl, first.name, 112.dp)
        }
        // Over video, a soft shadow keeps the words readable on a bright picture.
        val shadow = if (compact) Shadow(Color.Black.copy(alpha = 0.7f), blurRadius = 8f) else null
        Text(
            names(people),
            color = Color.White,
            style = (if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium).copy(shadow = shadow),
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            status(state, phase),
            color = Color.White.copy(alpha = if (compact) 1f else 0.8f),
            style = LocalTextStyle.current.copy(shadow = shadow),
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

@Composable
private fun names(people: List<CallPerson>): String {
    val first = people.firstOrNull()?.user?.name.orEmpty()
    return if (people.size <= 1) first else (people.size - 1).let { pluralStringResource(R.plurals.call_and_others, it, first, it) }
}

@Composable
private fun status(state: CallState, phase: CallPhase): String = when (phase) {
    CallPhase.STARTING -> stringResource(R.string.call_starting)
    CallPhase.CALLING -> stringResource(R.string.call_calling)
    CallPhase.RINGING -> stringResource(if (state.isVideo) R.string.call_incoming_video else R.string.call_incoming_voice)
    CallPhase.CONNECTING -> stringResource(R.string.call_connecting)
    CallPhase.ACTIVE -> elapsed()
    CallPhase.ENDED -> stringResource(
        when (state.end) {
            CallEnd.NO_ANSWER -> R.string.call_no_answer
            CallEnd.MISSED -> R.string.call_missed
            CallEnd.DECLINED -> R.string.call_declined
            CallEnd.BUSY -> R.string.call_busy
            CallEnd.FAILED -> R.string.call_failed
            CallEnd.NO_CONNECTION -> if (state.hasRelay) R.string.call_no_connection else R.string.call_no_connection_relay
            else -> R.string.call_ended
        },
    )
}

/** Time since this phone connected, as 1:05 or 1:02:05. */
@Composable
private fun elapsed(): String {
    val start = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val seconds by produceState(0L) {
        while (true) {
            value = (System.currentTimeMillis() - start.longValue) / 1000
            delay(1000)
        }
    }
    val h = seconds / 3600
    val m = seconds / 60 % 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Everyone else in the call: their video, or their photo while there isn't any. */
@Composable
private fun Tiles(people: List<CallPerson>, state: CallState, viewModel: CallViewModel, modifier: Modifier) {
    val rows = people.chunked(if (people.size <= 2) 1 else 2)
    Column(modifier) {
        rows.forEach { row ->
            Row(Modifier.weight(1f).fillMaxWidth()) {
                row.forEach { person ->
                    Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                        val id = person.user.id
                        if (id in state.videos) {
                            viewModel.Video(id, Modifier.fillMaxSize())
                        } else {
                            Avatar(person.user.avatarUrl, person.user.name, 88.dp)
                        }
                        if (people.size > 1 || state.links[id] == PeerLink.FAILED) {
                            val label = if (state.links[id] == PeerLink.FAILED) {
                                stringResource(R.string.call_peer_failed)
                            } else {
                                person.user.name
                            }
                            Text(
                                label,
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.align(Alignment.BottomStart).padding(12.dp)
                                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Controls(state: CallState, viewModel: CallViewModel) {
    // One dark bar holds the buttons, as on Instagram, so they read over any picture.
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(40.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Round(
            if (state.microphoneOn) Icons.Filled.Mic else Icons.Filled.MicOff,
            stringResource(if (state.microphoneOn) R.string.call_mute else R.string.call_unmute),
            selected = !state.microphoneOn,
            onClick = viewModel::toggleMicrophone,
        )
        if (state.isVideo) {
            Round(
                if (state.cameraOn) Icons.Filled.Videocam else Icons.Filled.VideocamOff,
                stringResource(if (state.cameraOn) R.string.call_camera_off else R.string.call_camera_on),
                selected = !state.cameraOn,
                onClick = viewModel::toggleCamera,
            )
            if (state.cameraOn) {
                Round(Icons.Filled.Cameraswitch, stringResource(R.string.call_switch_camera), onClick = viewModel::switchCamera)
            }
        }
        Round(
            Icons.AutoMirrored.Filled.VolumeUp,
            stringResource(if (state.speakerOn) R.string.call_speaker_off else R.string.call_speaker_on),
            selected = state.speakerOn,
            onClick = viewModel::toggleSpeaker,
        )
        Round(Icons.Filled.CallEnd, stringResource(R.string.call_hang_up), color = HangUpRed, onClick = viewModel::hangUp)
    }
}

@Composable
private fun Incoming(isVideo: Boolean, busy: Boolean, onDecline: () -> Unit, onAnswer: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(72.dp)) {
        Labelled(Icons.Filled.CallEnd, stringResource(R.string.call_decline), HangUpRed, enabled = !busy, onClick = onDecline)
        Labelled(
            if (isVideo) Icons.Filled.Videocam else Icons.Filled.Call,
            stringResource(R.string.call_answer),
            AnswerGreen,
            enabled = !busy,
            onClick = onAnswer,
        )
    }
}

@Composable
private fun Labelled(icon: ImageVector, label: String, color: Color, enabled: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Round(icon, label, color = color, size = 72, enabled = enabled, onClick = onClick)
        Text(label, color = Color.White)
    }
}

@Composable
private fun Round(
    icon: ImageVector,
    label: String,
    color: Color? = null,
    selected: Boolean = false,
    size: Int = 56,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val background = color ?: if (selected) Color.White else Color.White.copy(alpha = 0.18f)
    val content = if (color == null && selected) Backdrop else Color.White
    FilledIconButton(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = background, contentColor = content),
        modifier = Modifier.size(size.dp),
    ) { Icon(icon, contentDescription = label) }
}

@Composable
private fun Refused(onClose: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.call_needs_microphone), color = Color.White, textAlign = TextAlign.Center)
        OutlinedButton(onClick = onClose) { Text(stringResource(R.string.call_close), color = Color.White) }
    }
}

/** The other person's photo, large and blurred, darkened so the name and buttons stay readable. */
@Composable
private fun PhotoBackdrop(url: String?) {
    Box(Modifier.fillMaxSize().background(VyraColors.Night)) {
        // Blurring needs Android 12; older phones keep the plain dark background.
        if (url != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            RemoteImage(url, contentDescription = null, modifier = Modifier.fillMaxSize().blur(48.dp))
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
        }
    }
}

/** A call can be answered without unlocking the phone, like a phone call. */
@Composable
private fun ShowOverLockScreen() {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            activity.setShowWhenLocked(true)
            activity.setTurnScreenOn(true)
        }
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                activity.setShowWhenLocked(false)
                activity.setTurnScreenOn(false)
            }
        }
    }
}

@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

private const val ENDED_SHOWN_MS = 1_500L
