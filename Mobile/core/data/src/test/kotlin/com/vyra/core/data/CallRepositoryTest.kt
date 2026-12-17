package com.vyra.core.data

import com.squareup.moshi.Moshi
import com.vyra.core.common.AppConfig
import com.vyra.core.common.Outcome
import com.vyra.core.database.AccountDao
import com.vyra.core.database.AccountEntity
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.CallApi
import com.vyra.core.network.CallDto
import com.vyra.core.network.CallEvent
import com.vyra.core.network.CallParticipantDto
import com.vyra.core.network.ChatEvent
import com.vyra.core.network.ChatSocket
import com.vyra.core.network.IceConfigDto
import com.vyra.core.network.IceServerDto
import com.vyra.core.network.LiveEvent
import com.vyra.core.network.NewCallDto
import com.vyra.core.network.PageDto
import com.vyra.core.network.UserDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

private val dan = UserDto("u1", "dan", "Dan", null, false)
private val me = UserDto("me", "me", "Me", null, false)

private fun callDto(id: String = "k1", kind: String = "audio", status: String = "ringing") = CallDto(
    id, "c1", kind, status, dan,
    listOf(CallParticipantDto(dan, "joined"), CallParticipantDto(me, "invited")),
)

private class FakeCallApi : CallApi {
    var started: NewCallDto? = null
    val declined = mutableListOf<String>()

    override suspend fun start(conversationId: String, body: NewCallDto) = callDto(kind = body.kind).also { started = body }
    override suspend fun history(path: String) = PageDto(null, listOf(callDto().copy(createdAt = "2026-12-14T09:00:00Z", durationSeconds = 65)))
    override suspend fun call(id: String) = callDto(id)
    override suspend fun accept(id: String) = callDto(id, status = "active")
    override suspend fun decline(id: String) = callDto(id, status = "declined").also { declined += id }
    override suspend fun leave(id: String) = callDto(id, status = "ended")
    override suspend fun iceServers() = IceConfigDto(
        listOf(IceServerDto(listOf("stun:stun.example:3478")), IceServerDto(listOf("turn:t:3478"), "u", "p")),
        turnConfigured = true,
    )
}

private class FakeCallSocket : ChatSocket {
    val calls = MutableSharedFlow<CallEvent>()
    val sent = mutableListOf<List<Any?>>()
    override fun events(): Flow<ChatEvent> = emptyFlow()
    override val liveEvents: Flow<LiveEvent> = emptyFlow()
    override val callEvents: Flow<CallEvent> = calls
    override fun sendTyping(conversationId: String, isTyping: Boolean) = Unit
    override fun sendCallSignal(callId: String, to: String, signal: String, payload: Map<String, Any?>): Boolean {
        sent += listOf(callId, to, signal, payload)
        return true
    }
}

private object MeDao : AccountDao {
    override fun observe() = flowOf(AccountEntity("me", "me", "", true, "Me", null, false, "", "", "", false, 0, 0, 0))
    override suspend fun insert(account: AccountEntity) = Unit
    override suspend fun clear() = Unit
}

class CallRepositoryTest {
    private val api = FakeCallApi()
    private val socket = FakeCallSocket()

    private fun repository(scope: CoroutineScope) =
        DefaultCallRepository(api, ApiCaller(Moshi.Builder().build()), socket, MeDao, scope, AppConfig("http://localhost:8000/", "1", "", false))

    @Test fun `photos without the server's name are completed`() = runTest {
        // The server sends "/media/..." when it has no request to take its address from.
        val relative = callDto().copy(participants = listOf(CallParticipantDto(dan.copy(avatarUrl = "/media/a/dan.jpg"), "joined")))
        val full = callDto().copy(participants = listOf(CallParticipantDto(dan.copy(avatarUrl = "https://cdn.test/dan.jpg"), "joined")))
        val base = "http://localhost:8000/".toHttpUrl()
        assertEquals("http://localhost:8000/media/a/dan.jpg", relative.toCall(base).people.single().user.avatarUrl)
        assertEquals("https://cdn.test/dan.jpg", full.toCall(base).people.single().user.avatarUrl)
    }

    @Test fun `a call maps with who is in it`() = runTest {
        val repository = repository(this)
        val started = (repository.start("c1", video = true) as Outcome.Success).data
        assertEquals("video", api.started?.kind)
        assertTrue(started.isVideo)
        assertEquals(CallStatus.RINGING, started.status)
        assertEquals("dan", started.caller?.username)
        assertEquals(listOf(CallerState.JOINED, CallerState.INVITED), started.people.map { it.state })
        assertEquals(CallStatus.ENDED, callDto(status = "something new").toCall().status)
        val past = callDto().copy(createdAt = "2026-12-14T09:00:00Z", durationSeconds = 65).toCall()
        assertEquals(Instant.parse("2026-12-14T09:00:00Z") to 65, past.createdAt to past.durationSeconds)
        assertEquals(Instant.EPOCH, callDto().toCall().createdAt)

        val ice = (repository.iceConfig() as Outcome.Success).data
        assertTrue(ice.hasRelay)
        assertEquals(IceServer(listOf("turn:t:3478"), "u", "p"), ice.servers[1])
        assertEquals("me", repository.me())
    }

    @Test fun `a second call is declined while in one`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository(backgroundScope)
        val rang = mutableListOf<Call>()
        backgroundScope.launch { repository.incoming.collect { rang += it } }
        socket.calls.emit(CallEvent.Incoming(callDto("k1")))
        repository.setOngoing("k1")
        assertEquals("k1", repository.ongoing.value)
        socket.calls.emit(CallEvent.Incoming(callDto("k2")))
        repository.setOngoing(null)
        socket.calls.emit(CallEvent.Incoming(callDto("k3")))
        assertEquals(listOf("k1", "k3"), rang.map { it.id })
        assertEquals(listOf("k2"), api.declined)
    }

    @Test fun `signals pass through untouched, and unknown ones are dropped`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository(backgroundScope)
        val signals = mutableListOf<CallSignal>()
        backgroundScope.launch { repository.signals.take(1).toList(signals) }
        socket.calls.emit(CallEvent.Signal("k1", "u1", "hello", emptyMap()))
        socket.calls.emit(CallEvent.Signal("k1", "u1", "answer", mapOf("type" to "answer", "sdp" to "v=0")))
        assertEquals(CallSignal("k1", "u1", SignalKind.ANSWER, mapOf("type" to "answer", "sdp" to "v=0")), signals.single())

        assertTrue(repository.signal("k1", "u1", SignalKind.ICE_CANDIDATE, mapOf("candidate" to "c")))
        assertEquals(listOf("k1", "u1", "ice_candidate", mapOf("candidate" to "c")), socket.sent.single())
    }
}
