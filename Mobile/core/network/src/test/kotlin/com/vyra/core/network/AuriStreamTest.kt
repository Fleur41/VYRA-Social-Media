package com.vyra.core.network

import com.squareup.moshi.Moshi
import com.vyra.core.common.AppError
import com.vyra.core.common.Tokens
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val REPLY =
    """{"id": "r1", "role": "assistant", "content": "Hi there", "status": "complete", "feedback": "", """ +
        """"actions": [], "created_at": "2026-12-10T09:00:00Z"}"""

private const val DRAFT =
    """{"id": "a1", "kind": "follow_user", "kind_label": "Follow an account", "payload": {"username": "ben"}, """ +
        """"status": "proposed", "result": {}, "error": "", "expires_at": "2026-12-10T10:00:00Z", "created_at": "x"}"""

class AuriStreamTest {
    private val server = MockWebServer()
    private val moshi = Moshi.Builder().build()
    private lateinit var stream: OkHttpAuriStream

    @Before fun start() {
        server.start()
        val bearer = BearerInterceptor(MemoryTokenStore(Tokens("access", "refresh")))
        stream = OkHttpAuriStream(OkHttpClient.Builder().addInterceptor(bearer).build(), server.url("/").toString(), moshi, ApiCaller(moshi))
    }

    @After fun stop() = server.close()

    private fun sse(body: String) = server.enqueue(
        MockResponse.Builder().code(200).setHeader("Content-Type", "text/event-stream").body(body).build(),
    )

    @Test fun `text, drafts and the saved reply arrive in order`() = runBlocking {
        sse(
            "event: action\ndata: $DRAFT\n\n" +
                "event: delta\ndata: {\"text\": \"Hi \"}\n\n" +
                "event: start\ndata: {}\n\n" +
                "event: delta\ndata: {\"text\": \"there\"}\n\n" +
                "event: done\ndata: {\"user_message_id\": \"u1\", \"assistant_message\": $REPLY}\n\n",
        )
        val events = stream.send("s1", "hello").toList()

        assertEquals("ben", (events[0] as AuriStreamEvent.Draft).action.payload["username"])
        assertEquals(listOf("Hi ", "there"), events.filterIsInstance<AuriStreamEvent.Text>().map { it.text })
        val done = events.last() as AuriStreamEvent.Done
        assertEquals("u1" to "Hi there", done.userMessageId to done.reply.content)
        assertEquals(4, events.size) // the unknown "start" event is skipped
        val request = server.takeRequest()
        assertEquals("/api/v1/auri/sessions/s1/messages/stream/", request.url.encodedPath)
        assertEquals("Bearer access", request.headers["Authorization"])
        assertEquals("text/event-stream, application/json", request.headers["Accept"])
        assertEquals("""{"content":"hello"}""", request.body?.utf8())
    }

    @Test fun `an error event ends the reply with its message`() = runBlocking {
        sse("event: error\ndata: {\"code\": \"auri_quota_exceeded\", \"message\": \"Daily limit reached.\"}\n\n")
        val failed = stream.send("s1", "hi").toList().single() as AuriStreamEvent.Failed
        assertEquals("auri_quota_exceeded", (failed.error as AppError.Api).code)
        assertEquals("Daily limit reached.", failed.error.message)
    }

    @Test fun `a refusal before streaming is the API's error`() = runBlocking {
        server.enqueue(
            MockResponse.Builder().code(403)
                .body("""{"error": {"code": "auri_disabled", "message": "AURI is turned off in your settings."}}""")
                .build(),
        )
        val failed = stream.send("s1", "hi").first() as AuriStreamEvent.Failed
        assertEquals("auri_disabled", (failed.error as AppError.Api).code)
    }

    @Test fun `a stream that ends without done counts as a broken connection`() = runBlocking {
        sse("event: delta\ndata: {\"text\": \"Hal\"}\n\n")
        val events = stream.send("s1", "hi").toList()
        assertTrue(events.first() is AuriStreamEvent.Text)
        assertEquals(AuriStreamEvent.Failed(AppError.Offline), events.last())
    }

    @Test fun `data split over several lines is joined`() {
        val event = stream.parse("delta", "{\"text\":\n\"two lines\"}")
        assertEquals(AuriStreamEvent.Text("two lines"), event)
    }

    @Test fun `a reply the app can't read fails instead of hanging`() {
        assertEquals(AuriStreamEvent.Failed(AppError.Unexpected), stream.parse("done", "{\"nope\": 1}"))
    }
}
