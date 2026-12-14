package com.vyra.feature.calls

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.vyra.core.data.CallSignal
import com.vyra.core.data.IceConfig
import com.vyra.core.data.SignalKind
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.livekit.android.renderer.TextureViewRenderer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import livekit.org.webrtc.AudioSource
import livekit.org.webrtc.AudioTrack
import livekit.org.webrtc.Camera2Enumerator
import livekit.org.webrtc.CameraVideoCapturer
import livekit.org.webrtc.DataChannel
import livekit.org.webrtc.DefaultVideoDecoderFactory
import livekit.org.webrtc.DefaultVideoEncoderFactory
import livekit.org.webrtc.EglBase
import livekit.org.webrtc.IceCandidate
import livekit.org.webrtc.MediaConstraints
import livekit.org.webrtc.MediaStream
import livekit.org.webrtc.PeerConnection
import livekit.org.webrtc.PeerConnectionFactory
import livekit.org.webrtc.RendererCommon
import livekit.org.webrtc.RtpTransceiver
import livekit.org.webrtc.SdpObserver
import livekit.org.webrtc.SessionDescription
import livekit.org.webrtc.SurfaceTextureHelper
import livekit.org.webrtc.VideoSource
import livekit.org.webrtc.VideoTrack
import livekit.org.webrtc.audio.JavaAudioDeviceModule
import javax.inject.Inject

/** How the connection to one other person in the call is doing. */
enum class PeerLink { CONNECTING, CONNECTED, FAILED }

/** Sends WebRTC setup to one person in the call. */
fun interface SignalSender {
    fun send(to: String, kind: SignalKind, payload: Map<String, Any?>)
}

/**
 * The sound and pictures of one call, with a direct connection to each other person in it.
 * Made per call screen and [release]d with it. Everything is called on the main thread.
 */
interface CallMedia {
    /** By the other person's user id. */
    val links: StateFlow<Map<String, PeerLink>>

    /** Whose video has arrived. */
    val videos: StateFlow<Set<String>>

    /** Turns on the microphone, and the camera for a video call. */
    fun start(ice: IceConfig, video: Boolean, sender: SignalSender)

    /** Sets up a connection to [peer], if there isn't one. With [offer], this side starts it. */
    fun connect(peer: String, offer: Boolean)

    fun receive(signal: CallSignal)

    /** [peer] left. */
    fun drop(peer: String)

    fun setMicrophone(on: Boolean)
    fun setCamera(on: Boolean)
    fun switchCamera()
    fun setSpeaker(on: Boolean)

    /** The phone's ringtone, for an incoming call. */
    fun ring(on: Boolean)

    /** Hangs up every connection and turns everything off; this object can't be used again. */
    fun release()

    /** This phone's camera when [peer] is `null`. */
    @Composable
    fun Video(peer: String?, modifier: Modifier)
}

fun interface CallMediaFactory {
    fun create(): CallMedia
}

internal class WebRtcCallMediaFactory @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : CallMediaFactory {
    override fun create(): CallMedia = WebRtcCallMedia(context.applicationContext)
}

@Module
@InstallIn(SingletonComponent::class)
internal interface CallMediaModule {
    @Binds fun factory(factory: WebRtcCallMediaFactory): CallMediaFactory
}

private class Peer(val connection: PeerConnection) {
    /** ICE candidates that came before the other side's description. */
    val waiting = mutableListOf<IceCandidate>()
    var described = false
}

private class WebRtcCallMedia(private val context: Context) : CallMedia {
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val egl: EglBase by lazy { EglBase.create() }

    private var factory: PeerConnectionFactory? = null
    private var devices: JavaAudioDeviceModule? = null
    private var audioSource: AudioSource? = null
    private var microphone: AudioTrack? = null
    private var camera: CameraVideoCapturer? = null
    private var cameraHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private val localVideo = MutableStateFlow<VideoTrack?>(null)
    private var front = true

    private var iceServers: List<PeerConnection.IceServer> = emptyList()
    private var sender = SignalSender { _, _, _ -> }
    private val peers = mutableMapOf<String, Peer>()
    private val early = mutableMapOf<String, MutableList<IceCandidate>>()
    private val remoteVideo = MutableStateFlow<Map<String, VideoTrack>>(emptyMap())
    private val _links = MutableStateFlow<Map<String, PeerLink>>(emptyMap())

    private var ringtone: Ringtone? = null
    private var focus: AudioFocusRequest? = null
    private var released = false

    override val links = _links.asStateFlow()
    private val _videos = MutableStateFlow<Set<String>>(emptySet())
    override val videos = _videos.asStateFlow()

    override fun start(ice: IceConfig, video: Boolean, sender: SignalSender) {
        if (factory != null || released) return
        this.sender = sender
        iceServers = ice.servers.map { server ->
            PeerConnection.IceServer.builder(server.urls)
                .apply {
                    server.username?.let(::setUsername)
                    server.credential?.let(::setPassword)
                }
                .createIceServer()
        }
        initialize(context)
        val devices = JavaAudioDeviceModule.builder(context)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()
        this.devices = devices
        val factory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(devices)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .createPeerConnectionFactory()
        this.factory = factory
        audioSource = factory.createAudioSource(MediaConstraints())
        microphone = factory.createAudioTrack("microphone", audioSource)
        if (video) startCamera(factory)
        takeAudio()
        setSpeaker(video)
    }

    private fun startCamera(factory: PeerConnectionFactory) {
        val cameras = Camera2Enumerator(context)
        val name = cameras.deviceNames.let { names -> names.firstOrNull(cameras::isFrontFacing) ?: names.firstOrNull() } ?: return
        front = cameras.isFrontFacing(name)
        val capturer = cameras.createCapturer(name, null) ?: return
        val helper = SurfaceTextureHelper.create("camera", egl.eglBaseContext)
        val source = factory.createVideoSource(false)
        capturer.initialize(helper, context, source.capturerObserver)
        capturer.startCapture(WIDTH, HEIGHT, FPS)
        camera = capturer
        cameraHelper = helper
        videoSource = source
        localVideo.value = factory.createVideoTrack("camera", source)
    }

    override fun connect(peer: String, offer: Boolean) {
        val factory = factory ?: return
        if (peer in peers || released) return
        val config = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        val connection = factory.createPeerConnection(config, Observer(peer)) ?: run {
            _links.update { it + (peer to PeerLink.FAILED) }
            return
        }
        microphone?.let { connection.addTrack(it, listOf(STREAM)) }
        localVideo.value?.let { connection.addTrack(it, listOf(STREAM)) }
        val state = Peer(connection)
        early.remove(peer)?.let(state.waiting::addAll)
        peers[peer] = state
        _links.update { it + (peer to PeerLink.CONNECTING) }
        if (offer) {
            connection.createOffer(
                created { description -> describe(peer, connection, description, SignalKind.OFFER) },
                MediaConstraints(),
            )
        }
    }

    /** Uses [description] here, then sends it to [peer]. */
    private fun describe(peer: String, connection: PeerConnection, description: SessionDescription, kind: SignalKind) {
        connection.setLocalDescription(
            done { sender.send(peer, kind, mapOf("type" to kind.wire, "sdp" to description.description)) },
            description,
        )
    }

    override fun receive(signal: CallSignal) {
        if (factory == null || released) return
        val payload = signal.payload
        when (signal.kind) {
            SignalKind.OFFER -> {
                // Their offer may come before this phone heard that they joined.
                connect(signal.from, offer = false)
                val peer = peers[signal.from] ?: return
                val sdp = payload["sdp"] as? String ?: return
                peer.connection.setRemoteDescription(
                    done {
                        described(peer)
                        peer.connection.createAnswer(
                            created { answer -> describe(signal.from, peer.connection, answer, SignalKind.ANSWER) },
                            MediaConstraints(),
                        )
                    },
                    SessionDescription(SessionDescription.Type.OFFER, sdp),
                )
            }
            SignalKind.ANSWER -> {
                val peer = peers[signal.from] ?: return
                val sdp = payload["sdp"] as? String ?: return
                peer.connection.setRemoteDescription(
                    done { described(peer) },
                    SessionDescription(SessionDescription.Type.ANSWER, sdp),
                )
            }
            SignalKind.ICE_CANDIDATE -> {
                val candidate = IceCandidate(
                    payload["sdpMid"] as? String,
                    (payload["sdpMLineIndex"] as? Number)?.toInt() ?: 0,
                    payload["candidate"] as? String ?: return,
                )
                val peer = peers[signal.from]
                when {
                    peer == null -> early.getOrPut(signal.from) { mutableListOf() } += candidate
                    peer.described -> peer.connection.addIceCandidate(candidate)
                    else -> peer.waiting += candidate
                }
            }
        }
    }

    private fun described(peer: Peer) {
        if (peers.values.none { it === peer }) return
        peer.described = true
        peer.waiting.forEach(peer.connection::addIceCandidate)
        peer.waiting.clear()
    }

    override fun drop(peer: String) {
        early.remove(peer)
        remoteVideo.update { it - peer }
        _videos.value = remoteVideo.value.keys
        _links.update { it - peer }
        peers.remove(peer)?.connection?.dispose()
    }

    override fun setMicrophone(on: Boolean) {
        microphone?.setEnabled(on)
    }

    override fun setCamera(on: Boolean) {
        localVideo.value?.setEnabled(on)
        val capturer = camera ?: return
        if (on) capturer.startCapture(WIDTH, HEIGHT, FPS) else capturer.stopCapture()
    }

    override fun switchCamera() {
        camera?.switchCamera(
            object : CameraVideoCapturer.CameraSwitchHandler {
                override fun onCameraSwitchDone(isFrontCamera: Boolean) = main.post { front = isFrontCamera }.let { }
                override fun onCameraSwitchError(errorDescription: String?) = Unit
            },
        )
    }

    override fun setSpeaker(on: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (on) {
                audio.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    ?.let(audio::setCommunicationDevice)
            } else {
                audio.clearCommunicationDevice()
            }
        } else {
            @Suppress("DEPRECATION")
            audio.isSpeakerphoneOn = on
        }
    }

    override fun ring(on: Boolean) {
        if (!on) {
            ringtone?.stop()
            ringtone = null
            return
        }
        if (ringtone != null || released) return
        // Plays on the ringer's volume, so a silenced phone stays silent.
        ringtone = RingtoneManager.getRingtone(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))?.apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isLooping = true
            play()
        }
    }

    private fun takeAudio() {
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .build()
        audio.requestAudioFocus(request)
        focus = request
    }

    override fun release() {
        if (released) return
        released = true
        ring(false)
        // Screens still showing the pictures let go of them first.
        val video = localVideo.value
        localVideo.value = null
        remoteVideo.value = emptyMap()
        _videos.value = emptySet()
        peers.values.forEach { it.connection.dispose() }
        peers.clear()
        _links.value = emptyMap()
        runCatching { camera?.stopCapture() }
        camera?.dispose()
        cameraHelper?.dispose()
        video?.dispose()
        videoSource?.dispose()
        microphone?.dispose()
        audioSource?.dispose()
        factory?.dispose()
        devices?.release()
        if (factory != null) {
            focus?.let(audio::abandonAudioFocusRequest)
            setSpeaker(false)
            audio.mode = AudioManager.MODE_NORMAL
        }
        factory = null
        main.post { egl.release() }
    }

    @Composable
    override fun Video(peer: String?, modifier: Modifier) {
        val local by localVideo.collectAsState()
        val remote by remoteVideo.collectAsState()
        val track = if (peer == null) local else remote[peer]
        var renderer by remember { mutableStateOf<TextureViewRenderer?>(null) }
        AndroidView(
            factory = { context ->
                TextureViewRenderer(context).also {
                    it.init(egl.eglBaseContext, null)
                    it.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                    renderer = it
                }
            },
            // Like a mirror for this phone's front camera.
            update = { it.setMirror(peer == null && front) },
            onRelease = { it.release() },
            modifier = modifier,
        )
        DisposableEffect(track, renderer) {
            val sink = renderer
            if (sink != null) track?.addSink(sink)
            // The track may already be gone when the call ended.
            onDispose { if (sink != null) runCatching { track?.removeSink(sink) } }
        }
    }

    private inner class Observer(private val peer: String) : PeerConnection.Observer {
        override fun onIceCandidate(candidate: IceCandidate) = onMain {
            sender.send(
                peer,
                SignalKind.ICE_CANDIDATE,
                mapOf("candidate" to candidate.sdp, "sdpMid" to candidate.sdpMid, "sdpMLineIndex" to candidate.sdpMLineIndex),
            )
        }

        override fun onTrack(transceiver: RtpTransceiver) = onMain {
            val video = transceiver.receiver.track() as? VideoTrack ?: return@onMain
            if (peer !in peers) return@onMain
            remoteVideo.update { it + (peer to video) }
            _videos.value = remoteVideo.value.keys
        }

        override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) = onMain {
            val link = when (newState) {
                PeerConnection.PeerConnectionState.CONNECTED -> PeerLink.CONNECTED
                PeerConnection.PeerConnectionState.FAILED -> PeerLink.FAILED
                // Lost for a moment, for example when changing networks.
                PeerConnection.PeerConnectionState.DISCONNECTED -> PeerLink.CONNECTING
                else -> return@onMain
            }
            if (peer in peers) _links.update { it + (peer to link) }
        }

        override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
        override fun onAddStream(stream: MediaStream) = Unit
        override fun onRemoveStream(stream: MediaStream) = Unit
        override fun onDataChannel(channel: DataChannel) = Unit
        override fun onRenegotiationNeeded() = Unit
    }

    private fun onMain(work: () -> Unit) {
        main.post { if (!released) work() }
    }

    private fun created(then: (SessionDescription) -> Unit) = object : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription) = onMain { then(description) }
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) = Unit
        override fun onSetFailure(error: String?) = Unit
    }

    private fun done(then: () -> Unit) = object : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription) = Unit
        override fun onSetSuccess() = onMain(then)
        override fun onCreateFailure(error: String?) = Unit
        override fun onSetFailure(error: String?) = Unit
    }

    private companion object {
        const val STREAM = "vyra"
        const val WIDTH = 1280
        const val HEIGHT = 720
        const val FPS = 30

        @Volatile var initialized = false

        fun initialize(context: Context) {
            if (initialized) return
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions())
            initialized = true
        }
    }
}
