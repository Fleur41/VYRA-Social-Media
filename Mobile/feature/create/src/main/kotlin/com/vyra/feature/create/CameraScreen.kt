package com.vyra.feature.create

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.camera.compose.CameraXViewfinder
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vyra.core.data.Captures
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.ui.LightStatusIcons
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import javax.inject.Inject

/** What the camera makes. */
internal enum class CaptureKind(val photos: Boolean, val videos: Boolean) {
    PHOTO(true, false),
    VIDEO(false, true),
    BOTH(true, true),
}

/** Lives as long as the form the camera belongs to, and takes what the camera made with it. */
@HiltViewModel
class CameraViewModel @Inject constructor(internal val captures: Captures) : ViewModel() {
    override fun onCleared() = captures.clear()
}

/** Where a story's or reel's photo or video comes from: the camera, with the gallery one tap away. */
internal class MediaSource(val capturing: Boolean, val open: () -> Unit, val close: () -> Unit, val gallery: () -> Unit)

/** The camera opens right away, except for a draft. On phones without one, it's the gallery instead. */
@Composable
internal fun rememberMediaSource(type: PickVisualMedia.VisualMediaType, isDraft: Boolean, onPicked: (String) -> Unit): MediaSource {
    val context = LocalContext.current
    val hasCamera = remember { context.hasCamera }
    var capturing by rememberSaveable { mutableStateOf(hasCamera && !isDraft) }
    val gallery = rememberPicker(type, openAtOnce = !hasCamera && !isDraft) {
        onPicked(it)
        capturing = false
    }
    return MediaSource(capturing, open = { if (hasCamera) capturing = true else gallery() }, close = { capturing = false }, gallery)
}

internal val Context.hasCamera get() = packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

private val SHADE = Color.Black.copy(alpha = 0.45f)
private val RECORD_RED = Color(0xFFFF3B4E)

/** VYRA's own camera, full screen. [onGallery] is left out where the gallery is offered elsewhere. */
@Composable
internal fun CameraScreen(
    kind: CaptureKind,
    maxSeconds: Int,
    onCaptured: (String) -> Unit,
    onClose: () -> Unit,
    onGallery: (() -> Unit)? = null,
    viewModel: CameraViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val captured by rememberUpdatedState(onCaptured)
    var forVideo by rememberSaveable { mutableStateOf(!kind.photos) }
    var front by rememberSaveable { mutableStateOf(false) }
    val access = rememberCameraAccess(forVideo)
    val session = remember(owner) { CameraSession(context, owner, maxSeconds, viewModel.captures::newFile) { captured(it) } }

    LightStatusIcons()
    StayUpright()
    DisposableEffect(session) { onDispose(session::close) }
    LaunchedEffect(session, access.camera, front, forVideo) { if (access.camera) session.open(front, forVideo) }
    // Going back from a recording throws it away, and stays in the camera to try again.
    val leave = { if (session.recording) session.discardRecording() else onClose() }
    BackHandler(onBack = leave)

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .systemBarsPadding()
            .then(if (session.recording) Modifier.keepScreenOn() else Modifier),
    ) {
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            // The shape that is captured, so nothing outside the picture shows.
            Box(Modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(16.dp)).background(Color(0xFF1A1A1A))) {
                if (access.camera) Viewfinder(session)
            }
            if (!access.camera) NoAccess(access.ask, Modifier.align(Alignment.Center))
            TopRow(session, leave, Modifier.align(Alignment.TopCenter))
            Messages(session, micOff = forVideo && access.camera && !access.microphone, access.ask, Modifier.align(Alignment.BottomCenter))
        }
        if (kind == CaptureKind.BOTH) {
            KindTabs(forVideo, enabled = !session.recording && !session.takingPhoto) { forVideo = it }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
        ) {
            val idle = !session.recording && !session.takingPhoto
            if (onGallery != null) {
                SideButton(Icons.Outlined.PhotoLibrary, stringResource(R.string.camera_gallery), enabled = idle, onGallery)
            } else {
                Box(Modifier.size(48.dp))
            }
            Shutter(session, forVideo, enabled = access.camera && session.surface != null, maxSeconds)
            if (session.canFlip) {
                SideButton(Icons.Outlined.Cameraswitch, stringResource(R.string.camera_flip), enabled = idle) { front = !front }
            } else {
                Box(Modifier.size(48.dp))
            }
        }
    }
}

@Composable
private fun Viewfinder(session: CameraSession) {
    val surface = session.surface ?: return
    var focus by remember { mutableStateOf<Offset?>(null) }
    Box(Modifier.fillMaxSize()) {
        CameraXViewfinder(
            surfaceRequest = surface,
            modifier = Modifier.fillMaxSize(),
            isTapToFocusEnabled = true,
            onTapToFocus = { place, _ -> focus = place },
            isPinchToZoomEnabled = true,
        )
        focus?.let { place ->
            LaunchedEffect(place) {
                delay(900)
                focus = null
            }
            Box(
                Modifier
                    .offset { IntOffset(place.x.toInt() - 32.dp.roundToPx(), place.y.toInt() - 32.dp.roundToPx()) }
                    .size(64.dp)
                    .border(1.5.dp, Color.White, CircleShape),
            )
        }
    }
}

@Composable
private fun TopRow(session: CameraSession, onClose: () -> Unit, modifier: Modifier) {
    Box(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        SideButton(Icons.Filled.Close, stringResource(R.string.close), enabled = !session.takingPhoto, onClose)
        if (session.recording) {
            Text(
                DateUtils.formatElapsedTime(session.seconds.toLong()),
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(RECORD_RED, CircleShape)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        if (session.hasFlash) {
            Box(Modifier.align(Alignment.CenterEnd)) {
                SideButton(
                    if (session.flash) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                    stringResource(if (session.flash) R.string.camera_flash_off else R.string.camera_flash_on),
                    enabled = true,
                    session::toggleFlash,
                )
            }
        }
    }
}

@Composable
private fun Messages(session: CameraSession, micOff: Boolean, onAsk: () -> Unit, modifier: Modifier) {
    val problem = session.problem
    when {
        problem != null -> Text(
            stringResource(
                when (problem) {
                    CameraProblem.UNAVAILABLE -> R.string.camera_unavailable
                    CameraProblem.PHOTO_FAILED -> R.string.camera_photo_failed
                    CameraProblem.VIDEO_FAILED -> R.string.camera_video_failed
                },
            ),
            color = Color.White,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            modifier = modifier.padding(16.dp).background(SHADE, RoundedCornerShape(12.dp)).padding(12.dp),
        )
        micOff && !session.recording -> Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier.padding(16.dp).background(SHADE, CircleShape).padding(start = 16.dp),
        ) {
            Text(stringResource(R.string.camera_no_sound), color = Color.White, style = MaterialTheme.typography.bodyMedium)
            TextButton(onAsk) { Text(stringResource(R.string.camera_allow_mic), color = Color.White) }
        }
    }
}

@Composable
private fun NoAccess(onAsk: () -> Unit, modifier: Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.padding(32.dp),
    ) {
        Text(stringResource(R.string.camera_access_title), color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            stringResource(R.string.camera_access_body),
            color = Color.White.copy(alpha = 0.7f),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        TextButton(onAsk) { Text(stringResource(R.string.camera_allow), color = Color.White) }
    }
}

@Composable
private fun KindTabs(forVideo: Boolean, enabled: Boolean, onSelect: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        listOf(false to R.string.camera_photo, true to R.string.camera_video).forEach { (video, label) ->
            val selected = video == forVideo
            Box(
                Modifier
                    .clip(CircleShape)
                    .selectable(selected, enabled = enabled, role = Role.Tab) { onSelect(video) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 20.dp),
                Alignment.Center,
            ) {
                Text(
                    stringResource(label),
                    color = if (selected) Color.White else Color.White.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

/** White for a photo, red for a video; while recording, a square with how much of the longest video is used around it. */
@Composable
private fun Shutter(session: CameraSession, forVideo: Boolean, enabled: Boolean, maxSeconds: Int) {
    val label = stringResource(
        when {
            session.recording -> R.string.camera_stop
            forVideo -> R.string.camera_record
            else -> R.string.camera_take_photo
        },
    )
    Box(
        Modifier
            .size(80.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled && !session.takingPhoto, role = Role.Button) {
                when {
                    session.recording -> session.stopRecording()
                    forVideo -> session.startRecording()
                    else -> session.takePhoto()
                }
            }
            .semantics { contentDescription = label },
        Alignment.Center,
    ) {
        when {
            session.takingPhoto -> CircularProgressIndicator(Modifier.fillMaxSize(), color = Color.White)
            session.recording -> CircularProgressIndicator(
                progress = { session.seconds / maxSeconds },
                modifier = Modifier.fillMaxSize(),
                color = VyraColors.Violet,
                trackColor = Color.White.copy(alpha = 0.4f),
            )
            else -> Box(Modifier.fillMaxSize().border(4.dp, Color.White.copy(alpha = if (enabled) 1f else 0.4f), CircleShape))
        }
        val inside = (if (forVideo) RECORD_RED else Color.White).copy(alpha = if (enabled) 1f else 0.4f)
        if (session.recording) {
            Box(Modifier.size(30.dp).background(inside, RoundedCornerShape(6.dp)))
        } else {
            Box(Modifier.size(62.dp).background(inside, CircleShape))
        }
    }
}

@Composable
private fun SideButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick, enabled = enabled) {
        Box(Modifier.size(40.dp).background(SHADE, CircleShape), Alignment.Center) {
            Icon(icon, label, tint = Color.White.copy(alpha = if (enabled) 1f else 0.4f))
        }
    }
}

private class CameraAccess(val camera: Boolean, val microphone: Boolean, val ask: () -> Unit)

/** Asks for the camera when it opens, and for the microphone once a video is to be made. */
@Composable
private fun rememberCameraAccess(forVideo: Boolean): CameraAccess {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var camera by remember { mutableStateOf(context.allows(Manifest.permission.CAMERA)) }
    var microphone by remember { mutableStateOf(context.allows(Manifest.permission.RECORD_AUDIO)) }
    var pressed by remember { mutableStateOf(false) }
    val refresh = {
        camera = context.allows(Manifest.permission.CAMERA)
        microphone = context.allows(Manifest.permission.RECORD_AUDIO)
    }
    val launcher = rememberLauncherForActivityResult(RequestMultiplePermissions()) { results ->
        refresh()
        // After it was refused twice, Android no longer asks: only its settings can change it.
        val refused = results.filterValues { !it }.keys
        if (pressed && activity != null && refused.isNotEmpty() && refused.none { activity.canAsk(it) }) activity.openAppSettings()
        pressed = false
    }
    val ask = {
        val missing = listOfNotNull(
            Manifest.permission.CAMERA.takeIf { !camera },
            Manifest.permission.RECORD_AUDIO.takeIf { forVideo && !microphone },
        )
        if (missing.isNotEmpty()) launcher.launch(missing.toTypedArray())
    }
    // Each only once by itself: a "no" is an answer.
    var askedFor by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(forVideo) {
        val now = if (forVideo) "video" else "photo"
        if (now !in askedFor) {
            askedFor += now
            ask()
        }
    }
    // Back from the settings, it may be allowed.
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose { }
    }
    return CameraAccess(camera, microphone) {
        pressed = true
        ask()
    }
}

private fun Activity.canAsk(permission: String) = ActivityCompat.shouldShowRequestPermissionRationale(this, permission)

private fun Activity.openAppSettings() =
    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

/** Turning the phone would restart the camera, and end a recording. */
@Composable
private fun StayUpright() {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity) {
        val before = activity.requestedOrientation
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose { activity.requestedOrientation = before }
    }
}
