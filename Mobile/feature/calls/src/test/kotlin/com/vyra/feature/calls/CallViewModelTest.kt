package com.vyra.feature.calls

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
import com.vyra.core.data.SignalKind
import com.vyra.core.data.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// "a" sorts before "b", so Ada starts the connection between them.
private val ada = User("a", "ada", "Ada", null, false)
private val ben = User("b", "ben", "Ben", null, false)

private fun call(
    ada: CallerState = CallerState.JOINED,
    ben: CallerState = CallerState.INVITED,
    status: CallStatus = CallStatus.RINGING,
    caller: User = com.vyra.feature.calls.ada,
) = Call("k1", "c1", isVideo = false, status, caller, listOf(CallPerson(com.vyra.feature.calls.ada, ada), CallPerson(com.vyra.feature.calls.ben, ben)))

private class FakeCalls(private val me: String) : CallRepository {
    var current = call()
    var startError: AppError? = null
    var inCall: String? = null
    val asked = mutableListOf<String>()
    val sent = mutableListOf<Pair<String, SignalKind>>()
    override val incoming = emptyFlow<Call>()
    override val updates = MutableSharedFlow<Call>(extraBufferCapacity = 8)
    override val signals = MutableSharedFlow<CallSignal>(extraBufferCapacity = 8)

    override val ongoing = MutableStateFlow<String?>(null)
    override fun setOngoing(callId: String?) {
        inCall = callId
        ongoing.value = callId
    }
    override fun history(): Flow<PagingData<Call>> = emptyFlow()

    override suspend fun start(chatId: String, video: Boolean) =
        startError?.let { Outcome.Failure(it) } ?: Outcome.Success(current).also { asked += "start" }
    override suspend fun call(id: String) = Outcome.Success(current)
    override suspend fun accept(id: String) = Outcome.Success(
        current.copy(status = CallStatus.ACTIVE, people = current.people.map { if (it.user.id == me) it.copy(state = CallerState.JOINED) else it }),
    ).also { asked += "accept" }
    override suspend fun decline(id: String) = Outcome.Success(current).also { asked += "decline" }
    override suspend fun leave(id: String) = Outcome.Success(current)
    override fun leaveSoon(id: String) {
        asked += "leave"
    }
    override suspend fun iceConfig() = Outcome.Success(IceConfig(emptyList(), hasRelay = false))
    override fun signal(callId: String, to: String, kind: SignalKind, payload: Map<String, Any?>) = true.also { sent += to to kind }
    override suspend fun me() = me
}

private class FakeMedia : CallMedia {
    val log = mutableListOf<String>()
    var ringing = false
    var released = false
    override val links = MutableStateFlow<Map<String, PeerLink>>(emptyMap())
    override val videos = MutableStateFlow<Set<String>>(emptySet())
    override fun start(ice: IceConfig, video: Boolean, sender: SignalSender) {
        log += "start"
    }
    override fun connect(peer: String, offer: Boolean) {
        log += "connect $peer ${if (offer) "offer" else "wait"}"
    }
    override fun receive(signal: CallSignal) {
        log += "receive ${signal.kind}"
    }
    override fun drop(peer: String) {
        log += "drop $peer"
    }
    override fun setMicrophone(on: Boolean) {
        log += "mic $on"
    }
    override fun setCamera(on: Boolean) = Unit
    override fun switchCamera() = Unit
    override fun setSpeaker(on: Boolean) = Unit
    override fun ring(on: Boolean) {
        ringing = on
    }
    override fun release() {
        released = true
    }

    @Composable override fun Video(peer: String?, modifier: Modifier) = Unit
}

private class FakeTray : NotificationTray {
    val cleared = mutableListOf<String>()
    override fun clearChat(chatId: String) = Unit
    override fun clearCall(callId: String) {
        cleared += callId
    }
    override fun clearActivity() = Unit
    override fun clearAll() = Unit
}

private class FakeOngoing : OngoingCall {
    var shown: String? = null
    override val hangUps = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override fun show(name: String, video: Boolean) {
        shown = name
    }
    override fun hide() {
        shown = null
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CallViewModelTest {
    private val tray = FakeTray()
    private val ongoing = FakeOngoing()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `a new call rings the others, then connects when they answer`() {
        val calls = FakeCalls("a")
        val media = FakeMedia()
        val viewModel = CallViewModel(CallRoute(chatId = "c1"), calls, { media }, tray, ongoing)
        assertEquals(CallPhase.STARTING, viewModel.state.value.phase)

        viewModel.begin(camera = false)
        assertEquals(CallPhase.CALLING, viewModel.state.value.phase)
        assertEquals("k1", calls.inCall)
        assertEquals(listOf("start", "mic true"), media.log)

        calls.updates.tryEmit(call(ben = CallerState.JOINED, status = CallStatus.ACTIVE))
        assertEquals(CallPhase.CONNECTING, viewModel.state.value.phase)
        assertEquals("connect b offer", media.log.last())
        media.links.value = mapOf("b" to PeerLink.CONNECTED)
        assertEquals(CallPhase.ACTIVE, viewModel.state.value.phase)

        calls.updates.tryEmit(call(ben = CallerState.LEFT, status = CallStatus.ENDED))
        assertEquals(CallEnd.ENDED, viewModel.state.value.end)
        assertTrue(media.released)
        assertNull(calls.inCall)
    }

    @Test fun `answering an incoming call stops the ringing and waits for the offer`() {
        val calls = FakeCalls("b")
        val media = FakeMedia()
        val viewModel = CallViewModel(CallRoute(callId = "k1"), calls, { media }, tray, ongoing)
        assertEquals(CallPhase.RINGING, viewModel.state.value.phase)
        assertTrue(media.ringing)
        assertEquals("Ada", viewModel.state.value.others.single().user.name)

        viewModel.answer(camera = false)
        assertFalse(media.ringing)
        assertEquals(listOf("start", "mic true", "connect a wait"), media.log)
        calls.signals.tryEmit(CallSignal("k1", "a", SignalKind.OFFER, mapOf("sdp" to "v=0")))
        calls.signals.tryEmit(CallSignal("other", "a", SignalKind.OFFER, emptyMap()))
        assertEquals("receive OFFER", media.log.last())
        assertEquals(1, media.log.count { it.startsWith("receive") })
    }

    @Test fun `declining tells the server, and a caller who gives up ends the ringing`() {
        val declined = FakeCalls("b")
        val viewModel = CallViewModel(CallRoute(callId = "k1"), declined, { FakeMedia() }, tray, ongoing)
        viewModel.decline()
        assertEquals(listOf("decline"), declined.asked)
        assertEquals(CallEnd.HUNG_UP, viewModel.state.value.end)

        val media = FakeMedia()
        val calls = FakeCalls("b")
        val missed = CallViewModel(CallRoute(callId = "k1"), calls, { media }, tray, ongoing)
        calls.updates.tryEmit(call(ada = CallerState.LEFT, status = CallStatus.MISSED))
        assertEquals(CallEnd.MISSED, missed.state.value.end)
        assertFalse(media.ringing)
    }

    @Test fun `the caller hears there was no answer, or that the chat already has a call`() {
        val calls = FakeCalls("a")
        val viewModel = CallViewModel(CallRoute(chatId = "c1"), calls, { FakeMedia() }, tray, ongoing)
        viewModel.begin(camera = false)
        calls.updates.tryEmit(call(status = CallStatus.MISSED))
        assertEquals(CallEnd.NO_ANSWER, viewModel.state.value.end)

        val busy = FakeCalls("a").apply { startError = AppError.Api(409, "conflict", "A call is already in progress.") }
        val second = CallViewModel(CallRoute(chatId = "c1"), busy, { FakeMedia() }, tray, ongoing)
        second.begin(camera = false)
        assertEquals(CallEnd.BUSY, second.state.value.end)
    }

    @Test fun `signals that come before the microphone is on wait for it, and hanging up leaves`() {
        val calls = FakeCalls("b")
        val media = FakeMedia()
        val viewModel = CallViewModel(CallRoute(callId = "k1"), calls, { media }, tray, ongoing)
        calls.signals.tryEmit(CallSignal("k1", "a", SignalKind.ICE_CANDIDATE, mapOf("candidate" to "c")))
        assertTrue(media.log.none { it.startsWith("receive") })
        viewModel.answer(camera = false)
        assertEquals(1, media.log.count { it == "receive ICE_CANDIDATE" })

        viewModel.hangUp()
        assertTrue("leave" in calls.asked)
        assertEquals(CallPhase.ENDED, viewModel.state.value.phase)
    }

    @Test fun `in a call of two, a connection that fails ends the call`() {
        val calls = FakeCalls("a")
        calls.current = call(ben = CallerState.JOINED, status = CallStatus.ACTIVE)
        val media = FakeMedia()
        val viewModel = CallViewModel(CallRoute(callId = "k1"), calls, { media }, tray, ongoing)
        media.links.value = mapOf("b" to PeerLink.FAILED)
        assertEquals(CallEnd.NO_CONNECTION, viewModel.state.value.end)
        assertFalse(viewModel.state.value.hasRelay)
        assertTrue(calls.asked.contains("leave"))
    }

    @Test fun `answered from the notification, it stops the notification and goes on in the background`() {
        val calls = FakeCalls("b")
        calls.current = call().copy(isVideo = true)
        val viewModel = CallViewModel(CallRoute(callId = "k1", answer = true), calls, { FakeMedia() }, tray, ongoing)
        assertEquals(listOf("k1"), tray.cleared)
        assertTrue(viewModel.state.value.answerNow)
        // The route didn't say; the call does.
        assertTrue(viewModel.state.value.isVideo)

        viewModel.answer(camera = true)
        assertFalse(viewModel.state.value.answerNow)
        assertEquals("Ada", ongoing.shown)

        // "Hang up" in the notification.
        ongoing.hangUps.tryEmit(Unit)
        assertEquals(CallEnd.HUNG_UP, viewModel.state.value.end)
        assertNull(ongoing.shown)
        assertTrue("leave" in calls.asked)
    }
}

class CallOutcomeTest {
    @Test fun `past calls read from the side of the person looking`() {
        val answered = call(ben = CallerState.LEFT, status = CallStatus.ENDED)
        assertEquals(CallOutcome.OUTGOING, answered.outcomeFor("a"))
        assertEquals(CallOutcome.INCOMING, answered.outcomeFor("b"))

        val unanswered = call(status = CallStatus.MISSED)
        assertEquals(CallOutcome.NOT_ANSWERED, unanswered.outcomeFor("a"))
        assertEquals(CallOutcome.MISSED, unanswered.outcomeFor("b"))

        assertEquals(CallOutcome.DECLINED, call(ben = CallerState.DECLINED, status = CallStatus.DECLINED).outcomeFor("b"))
    }
}
