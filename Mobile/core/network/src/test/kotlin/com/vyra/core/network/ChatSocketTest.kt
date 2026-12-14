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

    @Test fun `live events are told apart from chat events`() {
        val comment = """{"type":"live.comment","data":{"id":"c9","session_id":"s1","author":{"id":"u1","username":"amina","display_name":"Amina","avatar_url":"/media/a.jpg","is_verified":false},"body":"Hi!","created_at":"2026-12-10T09:00:00Z"}}"""
        assertNull(socket.parse(comment))
        val parsed = socket.parseLive(comment) as LiveEvent.Comment
        assertEquals("s1", parsed.sessionId)
        assertEquals("Hi!", parsed.comment.body)
        assertEquals(
            LiveEvent.Removed("s1"),
            socket.parseLive("""{"type":"live.removed","data":{"session_id":"s1"}}"""),
        )
        assertEquals(
            LiveEvent.CommentRemoved("s1", "c9"),
            socket.parseLive("""{"type":"live.comment_removed","data":{"session_id":"s1","comment_id":"c9"}}"""),
        )
        assertNull(socket.parseLive("""{"type":"typing","data":{"conversation_id":"c1","user_id":"u1","is_typing":true}}"""))
        assertNull(socket.parseLive("""{"type":"live.updated","data":{"id":"s1"}}"""))
    }

    @Test fun `call events are told apart, and signals go to one person`() = runBlocking {
        val call = """{"id":"k1","conversation_id":"c1","kind":"video","status":"ringing","initiator":null,""" +
            """"participants":[{"user":{"id":"u1","username":"dan","display_name":"Dan","avatar_url":null,""" +
            """"is_verified":false},"state":"joined","joined_at":null,"left_at":null}],"created_at":"x"}"""
        val incoming = socket.parseCall("""{"type":"call.incoming","data":$call}""") as CallEvent.Incoming
        assertEquals("video", incoming.call.kind)
        assertEquals("joined", incoming.call.participants.single().state)
        assertTrue(socket.parseCall("""{"type":"call.updated","data":$call}""") is CallEvent.Updated)
        val signal = socket.parseCall(
            """{"type":"call.signal","data":{"call_id":"k1","from":"u1","signal":"offer","payload":{"type":"offer","sdp":"v=0"}}}""",
        )
        assertEquals(CallEvent.Signal("k1", "u1", "offer", mapOf("type" to "offer", "sdp" to "v=0")), signal)
        assertNull(socket.parseCall("""{"type":"typing","data":{"conversation_id":"c1","user_id":"u1","is_typing":true}}"""))
        assertNull(socket.parse("""{"type":"call.updated","data":$call}"""))

        assertFalse(socket.sendCallSignal("k1", "u2", "answer", mapOf("type" to "answer")))
        accept { it.send("""{"type":"connected","data":{"user_id":"1"}}""") }
        socket.events().test {
            awaitItem()
            assertTrue(socket.sendCallSignal("k1", "u2", "ice_candidate", mapOf("candidate" to "c", "sdpMLineIndex" to 0)))
            assertEquals(
                """{"action":"call.signal","call_id":"k1","to":"u2","signal":"ice_candidate",""" +
                    """"payload":{"candidate":"c","sdpMLineIndex":0}}""",
                received.poll(5, TimeUnit.SECONDS),
            )
            cancelAndIgnoreRemainingEvents()
        }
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
