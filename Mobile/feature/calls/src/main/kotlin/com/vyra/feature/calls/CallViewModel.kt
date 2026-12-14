package com.vyra.feature.calls

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Call
import com.vyra.core.data.CallPerson
import com.vyra.core.data.CallRepository
import com.vyra.core.data.CallSignal
import com.vyra.core.data.CallStatus
import com.vyra.core.data.CallerState
import com.vyra.core.data.IceConfig
import com.vyra.core.data.NotificationTray
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

/** A call to answer or rejoin ([callId]; with [answer], answered at once), or a new one to start in [chatId]. */
@Serializable
data class CallRoute(val callId: String = "", val chatId: String = "", val video: Boolean = false, val answer: Boolean = false)

enum class CallPhase {
    /** Asking for the microphone, or the server. */
    STARTING,

    /** Ringing the others. */
    CALLING,

    /** Someone is calling this person. */
    RINGING,
    CONNECTING,
    ACTIVE,
    ENDED,
}

enum class CallEnd {
    /** This person hung up or declined. */
    HUNG_UP,
    ENDED,

    /** Nobody answered this person's call. */
    NO_ANSWER,

    /** This person didn't answer in time, or the caller gave up. */
    MISSED,
    DECLINED,

    /** The chat already has a call going. */
    BUSY,

    /** The server didn't start it. */
    FAILED,

    /** The phones couldn't reach each other. */
    NO_CONNECTION,
}

data class CallState(
    val isVideo: Boolean,
    val call: Call? = null,
    val me: String? = null,
    val links: Map<String, PeerLink> = emptyMap(),
    val videos: Set<String> = emptySet(),
    val microphoneOn: Boolean = true,
    val cameraOn: Boolean = isVideo,
    val speakerOn: Boolean = isVideo,
    val hasRelay: Boolean = true,
    val end: CallEnd? = null,
    val busy: Boolean = false,
    val error: AppError? = null,
    /** Answered from the notification: the screen answers once it may use the microphone. */
    val answerNow: Boolean = false,
) {
    private val myState get() = call?.people?.find { it.user.id == me }?.state

    /** Everyone else, the caller included. */
    val others: List<CallPerson> get() = call?.people?.filter { it.user.id != me }.orEmpty()

    /** Others in the call now, or still being rung. */
    val present get() = others.filter { it.state == CallerState.JOINED || it.state == CallerState.INVITED }

    val phase: CallPhase
        get() {
            val call = call
            return when {
                end != null -> CallPhase.ENDED
                call == null || me == null -> CallPhase.STARTING
                myState == CallerState.INVITED -> CallPhase.RINGING
                others.none { it.state == CallerState.JOINED } -> CallPhase.CALLING
                links.values.any { it == PeerLink.CONNECTED } -> CallPhase.ACTIVE
                else -> CallPhase.CONNECTING
            }
        }
}

@HiltViewModel
class CallViewModel(
    route: CallRoute,
    private val calls: CallRepository,
    factory: CallMediaFactory,
    private val tray: NotificationTray,
    private val ongoing: OngoingCall,
) : ViewModel() {

    @Inject constructor(
        handle: SavedStateHandle,
        calls: CallRepository,
        factory: CallMediaFactory,
        tray: NotificationTray,
        ongoing: OngoingCall,
    ) : this(handle.toRoute<CallRoute>(), calls, factory, tray, ongoing)

    private val media = factory.create()
    private val chatId = route.chatId
    private var callId = route.callId
    private var joining: Job? = null
    private var mediaOn = false

    /** Signals that came before the media was ready. */
    private val waiting = mutableListOf<CallSignal>()

    private val _state = MutableStateFlow(CallState(isVideo = route.video, answerNow = route.answer))
    val state: StateFlow<CallState> = _state.asStateFlow()

    init {
        viewModelScope.launch { ongoing.hangUps.collect { hangUp() } }
        viewModelScope.launch { calls.updates.collect { if (it.id == callId) changed(it) } }
        viewModelScope.launch { calls.signals.collect { if (it.callId == callId) signal(it) } }
        viewModelScope.launch { media.videos.collect { videos -> _state.update { it.copy(videos = videos) } } }
        viewModelScope.launch {
            media.links.collect { links ->
                _state.update { it.copy(links = links) }
                // In a call of two, there's nobody left to talk to.
                val s = _state.value
                if (s.others.size == 1 && links.values.any { it == PeerLink.FAILED }) {
                    calls.leaveSoon(callId)
                    finish(CallEnd.NO_CONNECTION)
                }
            }
        }
        viewModelScope.launch {
            _state.update { it.copy(me = calls.me()) }
            if (callId.isNotEmpty()) load()
        }
    }

    private suspend fun load() {
        calls.setOngoing(callId)
        // This screen rings now, not the notification.
        tray.clearCall(callId)
        when (val result = calls.call(callId)) {
            is Outcome.Success -> {
                val video = result.data.isVideo
                _state.update { it.copy(isVideo = video, cameraOn = video, speakerOn = video) }
                changed(result.data)
            }
            is Outcome.Failure -> {
                _state.update { it.copy(error = result.error) }
                finish(CallEnd.FAILED)
            }
        }
    }

    /** A new call, once the microphone may be used. [camera]: the camera may be too. */
    fun begin(camera: Boolean) {
        if (callId.isNotEmpty() || chatId.isEmpty() || _state.value.busy) return
        _state.update { it.copy(busy = true, cameraOn = it.isVideo && camera) }
        viewModelScope.launch {
            when (val result = calls.start(chatId, _state.value.isVideo)) {
                is Outcome.Success -> {
                    callId = result.data.id
                    calls.setOngoing(callId)
                    _state.update { it.copy(busy = false) }
                    changed(result.data)
                }
                is Outcome.Failure -> {
                    val inUse = (result.error as? AppError.Api)?.status == CONFLICT
                    _state.update { it.copy(busy = false, error = result.error) }
                    finish(if (inUse) CallEnd.BUSY else CallEnd.FAILED)
                }
            }
        }
    }

    fun answer(camera: Boolean) {
        if (_state.value.phase != CallPhase.RINGING || _state.value.busy) return
        media.ring(false)
        _state.update { it.copy(busy = true, cameraOn = it.isVideo && camera, answerNow = false) }
        viewModelScope.launch {
            val result = calls.accept(callId)
            _state.update { it.copy(busy = false) }
            when (result) {
                is Outcome.Success -> changed(result.data)
                // It ended before the answer reached the server.
                is Outcome.Failure -> finish(CallEnd.MISSED)
            }
        }
    }

    fun decline() {
        if (callId.isNotEmpty()) viewModelScope.launch { calls.decline(callId) }
        finish(CallEnd.HUNG_UP)
    }

    fun hangUp() {
        if (callId.isNotEmpty()) calls.leaveSoon(callId)
        finish(CallEnd.HUNG_UP)
    }

    fun toggleMicrophone() {
        val on = !_state.value.microphoneOn
        media.setMicrophone(on)
        _state.update { it.copy(microphoneOn = on) }
    }

    fun toggleCamera() {
        val on = !_state.value.cameraOn
        media.setCamera(on)
        _state.update { it.copy(cameraOn = on) }
    }

    fun switchCamera() = media.switchCamera()

    fun toggleSpeaker() {
        val on = !_state.value.speakerOn
        media.setSpeaker(on)
        _state.update { it.copy(speakerOn = on) }
    }

    /** This phone's camera when [peer] is `null`. */
    @Composable
    fun Video(peer: String?, modifier: Modifier) = media.Video(peer, modifier)

    private fun changed(call: Call) {
        if (_state.value.end != null) return
        _state.update { it.copy(call = call) }
        if (!call.status.isLive) {
            finish(endOf(call))
            return
        }
        val mine = call.people.find { it.user.id == _state.value.me }?.state
        media.ring(mine == CallerState.INVITED)
        when (mine) {
            CallerState.JOINED -> {
                join()
                connect(call)
            }
            // Answered or declined on another phone.
            CallerState.DECLINED, CallerState.LEFT -> finish(CallEnd.ENDED)
            CallerState.INVITED, null -> Unit
        }
    }

    private fun endOf(call: Call) = when (call.status) {
        CallStatus.MISSED -> if (call.caller?.id == _state.value.me) CallEnd.NO_ANSWER else CallEnd.MISSED
        CallStatus.DECLINED -> CallEnd.DECLINED
        else -> CallEnd.ENDED
    }

    /** Turns on the microphone and camera, then connects to whoever is in the call. */
    private fun join() {
        if (joining != null) return
        joining = viewModelScope.launch {
            // Without the servers, phones on the same network still reach each other.
            val ice = (calls.iceConfig() as? Outcome.Success)?.data ?: IceConfig(emptyList(), hasRelay = false)
            if (_state.value.end != null) return@launch
            val s = _state.value
            _state.update { it.copy(hasRelay = ice.hasRelay) }
            media.start(ice, s.isVideo && s.cameraOn) { to, kind, payload -> calls.signal(callId, to, kind, payload) }
            media.setMicrophone(s.microphoneOn)
            media.setSpeaker(s.speakerOn)
            mediaOn = true
            ongoing.show(_state.value.others.joinToString { it.user.name }, s.isVideo && s.cameraOn)
            waiting.forEach(media::receive)
            waiting.clear()
            _state.value.call?.let(::connect)
        }
    }

    private fun connect(call: Call) {
        val me = _state.value.me ?: return
        if (!mediaOn) return
        call.people.filter { it.user.id != me }.forEach { person ->
            val peer = person.user.id
            when (person.state) {
                // Both sides agree on who starts, so two offers never cross.
                CallerState.JOINED -> media.connect(peer, offer = me < peer)
                CallerState.LEFT, CallerState.DECLINED -> media.drop(peer)
                CallerState.INVITED -> Unit
            }
        }
    }

    private fun signal(signal: CallSignal) {
        if (mediaOn) {
            media.receive(signal)
        } else if (waiting.size < MAX_WAITING) {
            waiting += signal
        }
    }

    private fun finish(end: CallEnd) {
        if (_state.value.end != null) return
        media.ring(false)
        media.release()
        ongoing.hide()
        calls.setOngoing(null)
        _state.update { it.copy(end = end) }
    }

    override fun onCleared() {
        // Leaving the screen any other way hangs up too: calls don't go on in the background yet.
        if (_state.value.end == null && callId.isNotEmpty()) calls.leaveSoon(callId)
        if (_state.value.end == null) calls.setOngoing(null)
        media.release()
        ongoing.hide()
    }

    private companion object {
        const val CONFLICT = 409
        const val MAX_WAITING = 200
    }
}
