package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import com.vyra.core.common.AppConfig
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

sealed interface ChatEvent {
    data object Connected : ChatEvent
    data class NewMessage(val message: MessageDto) : ChatEvent

    /** A video that was being prepared is ready, or failed. */
    data class Updated(val message: MessageDto) : ChatEvent

    @JsonClass(generateAdapter = true)
    data class Unsent(
        @Json(name = "conversation_id") val conversationId: String,
        @Json(name = "message_id") val messageId: String,
    ) : ChatEvent

    @JsonClass(generateAdapter = true)
    data class Reactions(
        @Json(name = "conversation_id") val conversationId: String,
        @Json(name = "message_id") val messageId: String,
        val reactions: List<MessageReactionDto>,
    ) : ChatEvent

    @JsonClass(generateAdapter = true)
    data class Read(
        @Json(name = "conversation_id") val conversationId: String,
        @Json(name = "user_id") val userId: String,
        @Json(name = "last_read_at") val lastReadAt: String,
    ) : ChatEvent

    @JsonClass(generateAdapter = true)
    data class Typing(
        @Json(name = "conversation_id") val conversationId: String,
        @Json(name = "user_id") val userId: String,
        @Json(name = "is_typing") val isTyping: Boolean,
    ) : ChatEvent
}

/** The connection ended. With [refused], the server didn't accept the token, which has usually expired. */
class ConnectionLost(val refused: Boolean, cause: Throwable? = null) : IOException(cause)

interface ChatSocket {
    /** Connects while collected. Never ends by itself: it fails with [ConnectionLost]. */
    fun events(): Flow<ChatEvent>

    /** Only told to the others if connected: nobody needs to know it later. */
    fun sendTyping(conversationId: String, isTyping: Boolean)
}

/** What the server tells us while the app is open. Everything else goes through [ChatApi]. */
@Singleton
internal class OkHttpChatSocket(
    private val client: OkHttpClient,
    private val baseUrl: String,
    moshi: Moshi,
) : ChatSocket {

    @Inject constructor(
        client: OkHttpClient,
        config: AppConfig,
        moshi: Moshi,
        bearer: BearerInterceptor,
        refresh: RefreshAuthenticator,
    ) : this(
        // The pings notice a connection that died without saying so, such as after changing networks.
        client.withSession(bearer, refresh).newBuilder().pingInterval(25, TimeUnit.SECONDS).build(),
        config.baseUrl,
        moshi,
    )

    private val envelopes = moshi.adapter(EnvelopeDto::class.java)
    private val typing = moshi.adapter(TypingDto::class.java)
    private val messages = moshi.adapter(MessageDto::class.java)
    private val unsent = moshi.adapter(ChatEvent.Unsent::class.java)
    private val reactions = moshi.adapter(ChatEvent.Reactions::class.java)
    private val read = moshi.adapter(ChatEvent.Read::class.java)
    private val typed = moshi.adapter(ChatEvent.Typing::class.java)

    @Volatile private var open: WebSocket? = null

    override fun events(): Flow<ChatEvent> = callbackFlow {
        val request = Request.Builder()
            .url(baseUrl + "ws/")
            // The server only accepts connections from its own address.
            .header("Origin", baseUrl.trimEnd('/'))
            .build()
        val socket = client.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    parse(text)?.let(::trySend)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(NORMAL, null)
                    close(ConnectionLost(refused = code in REFUSED))
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    close(ConnectionLost(refused = response?.code == 403 || response?.code == 401, cause = t))
                }
            },
        )
        open = socket
        awaitClose {
            if (open === socket) open = null
            socket.close(NORMAL, null)
        }
    }.buffer(Channel.UNLIMITED)

    override fun sendTyping(conversationId: String, isTyping: Boolean) {
        open?.send(typing.toJson(TypingDto("typing", conversationId, isTyping)))
    }

    /** `null` for events this version doesn't know. */
    internal fun parse(text: String): ChatEvent? = try {
        val event = envelopes.fromJson(text)
        when (event?.type) {
            "connected" -> ChatEvent.Connected
            "message.new" -> messages.fromJsonValue(event.data)?.let(ChatEvent::NewMessage)
            "message.updated" -> messages.fromJsonValue(event.data)?.let(ChatEvent::Updated)
            "message.unsent" -> unsent.fromJsonValue(event.data)
            "message.reactions" -> reactions.fromJsonValue(event.data)
            "conversation.read" -> read.fromJsonValue(event.data)
            "typing" -> typed.fromJsonValue(event.data)
            else -> null
        }
    } catch (_: IOException) {
        null
    } catch (_: JsonDataException) {
        null
    }

    private companion object {
        const val NORMAL = 1000
        val REFUSED = setOf(4401, 4403)
    }
}

@JsonClass(generateAdapter = true)
internal data class EnvelopeDto(val type: String, val data: Any?)

@JsonClass(generateAdapter = true)
internal data class TypingDto(
    val action: String,
    @Json(name = "conversation_id") val conversationId: String,
    @Json(name = "is_typing") val isTyping: Boolean,
)
