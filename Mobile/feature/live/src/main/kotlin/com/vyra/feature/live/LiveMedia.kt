package com.vyra.feature.live

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.livekit.android.LiveKit
import io.livekit.android.events.DisconnectReason
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.Room
import io.livekit.android.room.track.CameraPosition
import io.livekit.android.room.track.LocalVideoTrack
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import livekit.org.webrtc.RendererCommon
import javax.inject.Inject

enum class MediaState {
    IDLE,
    CONNECTING,
    CONNECTED,

    /** Lost for a moment; the media server tries again by itself. */
    RECONNECTING,

    /** Gone for good, for example because the live ended or the host removed this person. */
    LOST,
}

/** The video and sound of one live. Made per screen and [release]d with it. */
interface LiveMedia {
    val state: StateFlow<MediaState>

    /** Whether there's a picture to show: the host's camera, or this phone's when hosting. */
    val hasVideo: StateFlow<Boolean>

    /** Throws if the media server can't be reached. With [publish], the camera and microphone go on air. */
    suspend fun connect(url: String, token: String, publish: Boolean)

    suspend fun setMicrophone(on: Boolean)
    fun switchCamera()

    /** Stops the video and sound; this object can't be used again. */
    fun release()

    @Composable
    fun Video(modifier: Modifier)
}

fun interface LiveMediaFactory {
    fun create(): LiveMedia
}

internal class LiveKitMediaFactory @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : LiveMediaFactory {
    override fun create(): LiveMedia = LiveKitMedia(context)
}

@Module
@InstallIn(SingletonComponent::class)
internal interface LiveMediaModule {
    @Binds fun factory(factory: LiveKitMediaFactory): LiveMediaFactory
}

private class LiveKitMedia(context: Context) : LiveMedia {
    private val room: Room = LiveKit.create(context.applicationContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(MediaState.IDLE)
    private val track = MutableStateFlow<VideoTrack?>(null)
    private val _hasVideo = MutableStateFlow(false)
    private var front = true

    override val state = _state.asStateFlow()
    override val hasVideo = _hasVideo.asStateFlow()

    override suspend fun connect(url: String, token: String, publish: Boolean) {
        _state.value = MediaState.CONNECTING
        scope.launch { room.events.collect { handle(it) } }
        try {
            room.connect(url, token)
            if (publish) {
                room.localParticipant.setCameraEnabled(true)
                room.localParticipant.setMicrophoneEnabled(true)
                show(room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? LocalVideoTrack)
            } else {
                // The host may already be on air; later video arrives as an event.
                show(room.remoteParticipants.values.firstNotNullOfOrNull { it.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack })
            }
            _state.value = MediaState.CONNECTED
        } catch (e: Exception) {
            _state.value = MediaState.LOST
            throw e
        }
    }

    private fun handle(event: RoomEvent) {
        when (event) {
            is RoomEvent.TrackSubscribed -> (event.track as? VideoTrack)?.let(::show)
            is RoomEvent.TrackUnsubscribed -> if (event.track == track.value) show(null)
            is RoomEvent.Reconnecting -> _state.value = MediaState.RECONNECTING
            is RoomEvent.Reconnected -> _state.value = MediaState.CONNECTED
            is RoomEvent.Disconnected -> if (event.reason != DisconnectReason.CLIENT_INITIATED) _state.value = MediaState.LOST
            else -> Unit
        }
    }

    private fun show(video: VideoTrack?) {
        track.value = video
        _hasVideo.value = video != null
    }

    override suspend fun setMicrophone(on: Boolean) {
        room.localParticipant.setMicrophoneEnabled(on)
    }

    override fun switchCamera() {
        val camera = room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? LocalVideoTrack ?: return
        front = !front
        camera.switchCamera(position = if (front) CameraPosition.FRONT else CameraPosition.BACK)
    }

    override fun release() {
        scope.cancel()
        room.disconnect()
        room.release()
    }

    @Composable
    override fun Video(modifier: Modifier) {
        val video by track.collectAsState()
        var renderer by remember { mutableStateOf<TextureViewRenderer?>(null) }
        // The host sees their own front camera like a mirror; viewers see it the right way round.
        val mirrored = video is LocalVideoTrack && front
        AndroidView(
            factory = { context ->
                TextureViewRenderer(context).also {
                    room.initVideoRenderer(it)
                    it.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                    renderer = it
                }
            },
            update = { it.setMirror(mirrored) },
            onRelease = { it.release() },
            modifier = modifier,
        )
        DisposableEffect(video, renderer) {
            val sink = renderer
            if (sink != null) video?.addRenderer(sink)
            onDispose { if (sink != null) video?.removeRenderer(sink) }
        }
    }
}
