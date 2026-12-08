package com.vyra.core.network

import app.cash.turbine.test
import com.squareup.moshi.Moshi
import com.vyra.core.common.Tokens
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class ChatSocketTest {
    private val server = MockWebServer()
    private val elsewhere = MockWebServer()
    private val moshi = Moshi.Builder().build()
    private val store = MemoryTokenStore(Tokens("access", "refresh"))
    private val bearer = BearerInterceptor(store)
    private lateinit var refresh: RefreshAuthenticator
    private lateinit var socket: OkHttpChatSocket
    private val received = LinkedBlockingQueue<String>()

    @Before fun start() {
        server.start()
        elsewhere.start()
        val public = Retrofit.Builder().baseUrl(server.url("/"))
            .addConverterFactory(MoshiConverterFactory.create(moshi)).build().create(PublicApi::class.java)
        refresh = RefreshAuthenticator(store, public)
        socket = OkHttpChatSocket(OkHttpClient().withSession(bearer, refresh), server.url("/").toString(), moshi)
    }

    @After fun stop() {
        server.close()
        elsewhere.close()
    }

    private fun accept(onOpen: (WebSocket) -> Unit) = server.enqueue(
        MockResponse.Builder().webSocketUpgrade(
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) = onOpen(webSocket)
                override fun onMessage(webSocket: WebSocket, text: String) {
                    received += text
                }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(code, null)
                }
            },
        ).build(),
    )

    @Test fun `sends the token in a header, never in the address`() = runBlocking {
        accept { it.send("""{"type":"connected","data":{"user_id":"1"}}""") }
        socket.events().test {
            assertEquals(ChatEvent.Connected, awaitItem())
            val request = server.takeRequest()
            assertEquals("/ws/", request.target)
            assertEquals("Bearer access", request.headers["Authorization"])
            assertEquals(server.url("/").toString().trimEnd('/'), request.headers["Origin"])
            socket.sendTyping("c1", true)
            assertEquals(
                """{"action":"typing","conversation_id":"c1","is_typing":true}""",
                received.poll(5, TimeUnit.SECONDS),
            )
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `tells an expired token from a lost connection`() = runBlocking {
        accept { it.close(4403, null) }
        socket.events().test { assertTrue((awaitError() as ConnectionLost).refused) }
        server.enqueue(MockResponse.Builder().code(403).build())
        socket.events().test { assertTrue((awaitError() as ConnectionLost).refused) }
        accept { it.close(1012, null) }
        socket.events().test { assertFalse((awaitError() as ConnectionLost).refused) }
    }

    @Test fun `unknown and broken events are skipped`() {
        assertNull(socket.parse("""{"type":"call.incoming","data":{"id":"1"}}"""))
        assertNull(socket.parse("""{"type":"message.new","data":{"id":"1"}}"""))
        assertNull(socket.parse("oops"))
        assertEquals(
            ChatEvent.Typing("c1", "u1", true),
            socket.parse("""{"type":"typing","data":{"conversation_id":"c1","user_id":"u1","is_typing":true}}"""),
        )
    }

    @Test fun `media elsewhere never gets the token`() {
        val client = OkHttpClient().forMedia(server.url("/").toString(), bearer, refresh)
        fun get(url: String) = client.newCall(Request.Builder().url(url).build()).execute().use { it.code }

        server.enqueue(
            MockResponse.Builder().code(302).addHeader("Location", elsewhere.url("/private.jpg?signature=1")).build(),
        )
        elsewhere.enqueue(MockResponse.Builder().build())
        assertEquals(200, get(server.url("/api/v1/messages/attachments/1/").toString()))
        assertEquals("Bearer access", server.takeRequest().headers["Authorization"])
        assertNull(elsewhere.takeRequest().headers["Authorization"])

        // Not even when it asks for one.
        elsewhere.enqueue(MockResponse.Builder().code(401).build())
        assertEquals(401, get(elsewhere.url("/api/v1/photo.jpg").toString()))
        assertNull(elsewhere.takeRequest().headers["Authorization"])
        assertEquals(2, elsewhere.requestCount)
    }
}
