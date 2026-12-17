package com.vyra.core.data

import androidx.paging.PagingData
import com.vyra.core.common.AppConfig
import com.vyra.core.common.AppScope
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.database.AccountDao
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.CallApi
import com.vyra.core.network.CallDto
import com.vyra.core.network.CallEvent
import com.vyra.core.network.ChatSocket
import com.vyra.core.network.NewCallDto
import com.vyra.core.network.UserDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

enum class CallStatus {
    RINGING,
    ACTIVE,
    ENDED,

    /** Nobody answered, or the caller gave up first. */
    MISSED,

    /** Everyone who was called said no. */
    DECLINED,
    ;

    val isLive get() = this == RINGING || this == ACTIVE
}

enum class CallerState { INVITED, JOINED, DECLINED, LEFT }

data class CallPerson(val user: User, val state: CallerState)

data class Call(
    val id: String,
    val chatId: String,
    val isVideo: Boolean,
    val status: CallStatus,
    /** Who started it; `null` if their account is gone. */
    val caller: User?,
    /** Everyone in it, the caller included. */
    val people: List<CallPerson>,
    val createdAt: Instant = Instant.EPOCH,
    /** How long it lasted, once it has ended after being answered. */
    val durationSeconds: Int? = null,
)

data class IceServer(val urls: List<String>, val username: String?, val credential: String?)

data class IceConfig(
    val servers: List<IceServer>,
    /** Without a relay, calls between some networks can't connect. */
    val hasRelay: Boolean,
)

enum class SignalKind(val wire: String) {
    OFFER("offer"),
    ANSWER("answer"),
    ICE_CANDIDATE("ice_candidate"),
}

/** WebRTC setup from another person in a call. [payload] is passed on untouched. */
data class CallSignal(val callId: String, val from: String, val kind: SignalKind, val payload: Map<String, Any?>)

/** Voice and video calls in chats. Events only arrive while the chat connection is open. */
interface CallRepository {
    /** Calls for this person, while they aren't in another one: then the new one is declined. */
    val incoming: Flow<Call>

    /** Someone answered, declined, joined or left, or the call ended. */
    val updates: Flow<Call>

    val signals: Flow<CallSignal>

    /** The call this phone is in, so another doesn't ring over it. */
    val ongoing: StateFlow<String?>

    fun setOngoing(callId: String?)

    /** This person's calls, newest first. */
    fun history(): Flow<PagingData<Call>>

    suspend fun start(chatId: String, video: Boolean): Outcome<Call>
    suspend fun call(id: String): Outcome<Call>
    suspend fun accept(id: String): Outcome<Call>
    suspend fun decline(id: String): Outcome<Call>

    /** Hangs up, or cancels a call nobody has answered yet. */
    suspend fun leave(id: String): Outcome<Call>

    /** [leave], even after the screen that asked is gone. */
    fun leaveSoon(id: String)

    suspend fun iceConfig(): Outcome<IceConfig>

    /** `false` if not connected. */
    fun signal(callId: String, to: String, kind: SignalKind, payload: Map<String, Any?>): Boolean

    /** This person's id. */
    suspend fun me(): String?
}

@Singleton
internal class DefaultCallRepository @Inject constructor(
    private val api: CallApi,
    private val caller: ApiCaller,
    private val socket: ChatSocket,
    private val accounts: AccountDao,
    @AppScope private val scope: CoroutineScope,
    config: AppConfig,
) : CallRepository {
    private val base = config.baseUrl.toHttpUrl()

    private val _ongoing = MutableStateFlow<String?>(null)
    override val ongoing = _ongoing.asStateFlow()

    override val incoming = socket.callEvents.filterIsInstance<CallEvent.Incoming>()
        .map { it.call.toCall(base) }
        .filter { call ->
            val busy = _ongoing.value.let { it != null && it != call.id }
            if (busy) scope.launch { decline(call.id) }
            !busy
        }

    override val updates = socket.callEvents.filterIsInstance<CallEvent.Updated>().map { it.call.toCall(base) }

    override val signals = socket.callEvents.filterIsInstance<CallEvent.Signal>().mapNotNull { event ->
        SignalKind.entries.find { it.wire == event.signal }?.let { CallSignal(event.callId, event.from, it, event.payload) }
    }

    override fun setOngoing(callId: String?) {
        _ongoing.value = callId
    }

    override fun history() = apiPager(caller, HISTORY, api::history) { it.toCall(base) }

    override suspend fun start(chatId: String, video: Boolean) =
        caller.call { api.start(chatId, NewCallDto(if (video) "video" else "audio")) }.map { it.toCall(base) }

    override suspend fun call(id: String) = caller.call { api.call(id) }.map { it.toCall(base) }

    override suspend fun accept(id: String) = caller.call { api.accept(id) }.map { it.toCall(base) }

    override suspend fun decline(id: String) = caller.call { api.decline(id) }.map { it.toCall(base) }

    override suspend fun leave(id: String) = caller.call { api.leave(id) }.map { it.toCall(base) }

    override fun leaveSoon(id: String) {
        scope.launch { leave(id) }
    }

    override suspend fun iceConfig() = caller.call { api.iceServers() }.map { config ->
        IceConfig(config.iceServers.map { IceServer(it.urls, it.username, it.credential) }, config.turnConfigured)
    }

    override fun signal(callId: String, to: String, kind: SignalKind, payload: Map<String, Any?>) =
        socket.sendCallSignal(callId, to, kind.wire, payload)

    override suspend fun me() = accounts.observe().first()?.id
}

/**
 * [base] completes photo addresses that come without our server's name, as calls and their live
 * events send them.
 */
internal fun CallDto.toCall(base: HttpUrl? = null): Call {
    fun UserDto.mapped() = toUser().let { user ->
        user.copy(avatarUrl = user.avatarUrl?.let { url -> base?.resolve(url)?.toString() ?: url })
    }
    return Call(
    id = id,
    chatId = conversationId,
    isVideo = kind == "video",
    // Unknown words from a newer server count as over, so nothing rings forever.
    status = CallStatus.entries.find { it.name.equals(status, ignoreCase = true) } ?: CallStatus.ENDED,
    caller = initiator?.mapped(),
    people = participants.map { p ->
        CallPerson(p.user.mapped(), CallerState.entries.find { it.name.equals(p.state, ignoreCase = true) } ?: CallerState.LEFT)
    },
    createdAt = runCatching { Instant.parse(createdAt) }.getOrDefault(Instant.EPOCH),
    durationSeconds = durationSeconds,
    )
}

private const val HISTORY = "api/v1/calls/"
