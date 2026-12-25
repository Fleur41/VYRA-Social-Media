package com.vyra.core.data

import com.squareup.moshi.Moshi
import com.vyra.core.common.AppConfig
import com.vyra.core.common.Outcome
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.CallEvent
import com.vyra.core.network.ChatEvent
import com.vyra.core.network.ChatSocket
import com.vyra.core.network.LiveApi
import com.vyra.core.network.LiveChatSettingDto
import com.vyra.core.network.LiveCommentBodyDto
import com.vyra.core.network.LiveCommentDto
import com.vyra.core.network.LiveCredentialsDto
import com.vyra.core.network.LiveEvent
import com.vyra.core.network.LiveJoinDto
import com.vyra.core.network.LiveSessionDto
import com.vyra.core.network.LiveTimeDto
import com.vyra.core.network.LiveViewerDto
import com.vyra.core.network.NewLiveDto
import com.vyra.core.network.PageDto
import com.vyra.core.network.RecordingNoticeDto
import com.vyra.core.network.UserDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

private val host = UserDto("u1", "amina", "Amina", "/media/avatars/a.jpg", false)

private fun session(status: String = "live", reason: String = "") = LiveSessionDto(
    "s1", host, "Cooking ugali", "public", null, status, null, "2026-12-10T09:00:00Z", reason, true, 4, 6,
    RecordingNoticeDto(false, "Lives on VYRA aren't recorded."),
)

private fun comment(n: Int) = LiveCommentDto("c$n", "s1", host, "Hello $n", "2026-12-10T09:%02d:00Z".format(n % 60))

private class FakeLiveApi : LiveApi {
    var commentCount = 250
    var created: NewLiveDto? = null

    override suspend fun lives(path: String) = PageDto(null, listOf(session()))
    override suspend fun live(id: String) = session()
    override suspend fun create(body: NewLiveDto) = session("scheduled").also { created = body }
    var movedTo: String? = null
    override suspend fun reschedule(id: String, body: LiveTimeDto) = session("scheduled").also { movedTo = body.scheduledFor }
    override suspend fun addReminder(id: String) = session("scheduled").copy(viewerRemind = true)
    override suspend fun removeReminder(id: String) = session("scheduled")
    override suspend fun cancel(id: String) = Unit
    override suspend fun setChat(id: String, body: LiveChatSettingDto) = session()
    override suspend fun start(id: String) = LiveJoinDto(session(), LiveCredentialsDto("ws://localhost:7880", "t"))
    override suspend fun end(id: String) = session("ended", "host")
    override suspend fun join(id: String) = LiveJoinDto(session(), LiveCredentialsDto("ws://localhost:7880", "t"))
    override suspend fun leave(id: String) = Unit
    override suspend fun viewers(path: String) = PageDto<LiveViewerDto>(null, emptyList())
    override suspend fun removeViewer(id: String, username: String) = Unit

    // Pages of 50, oldest first, like the server.
    override suspend fun comments(path: String): PageDto<LiveCommentDto> {
        val from = path.substringAfter("from=", "0").toInt()
        val until = minOf(from + 50, commentCount)
        val next = if (until < commentCount) "http://localhost:8000/api/v1/lives/s1/comments/?from=$until" else null
        return PageDto(next, (from until until).map(::comment))
    }

    override suspend fun comment(id: String, body: LiveCommentBodyDto) = comment(1)
    override suspend fun deleteComment(id: String) = Unit
}

private class FakeLiveSocket : ChatSocket {
    val live = MutableSharedFlow<LiveEvent>()
    override val liveEvents: Flow<LiveEvent> = live
    override fun events(): Flow<ChatEvent> = emptyFlow()
    override fun sendTyping(conversationId: String, isTyping: Boolean) = Unit
    override val callEvents: Flow<CallEvent> = emptyFlow()
    override fun sendCallSignal(callId: String, to: String, signal: String, payload: Map<String, Any?>) = false
}

class LiveRepositoryTest {
    private val api = FakeLiveApi()
    private val socket = FakeLiveSocket()
    private val repository = DefaultLiveRepository(
        api,
        ApiCaller(Moshi.Builder().build()),
        socket,
        AppConfig("http://localhost:8000/", "1.0", "", logNetwork = false),
    )

    @Test fun `a planned community live sends its time and community`() = runTest {
        repository.create(" Q&A ", LiveAudience.COMMUNITY, true, "makers", Instant.parse("2027-01-05T06:00:00Z"))
        assertEquals(NewLiveDto("Q&A", "community", true, "makers", "2027-01-05T06:00:00Z"), api.created)
        repository.reschedule("s1", Instant.parse("2027-01-06T06:00:00Z"))
        assertEquals("2027-01-06T06:00:00Z", api.movedTo)
        assertEquals(true, (repository.setReminder("s1", true) as Outcome.Success).data.hasReminder)
        assertEquals(false, (repository.setReminder("s1", false) as Outcome.Success).data.hasReminder)
    }

    @Test fun `only the newest comments are kept, oldest first`() = runTest {
        val comments = (repository.comments("s1") as Outcome.Success).data
        assertEquals(LiveRepository.LATEST_COMMENTS, comments.size)
        assertEquals("c150", comments.first().id)
        assertEquals("c249", comments.last().id)
    }

    @Test fun `a live keeps its notice and how it ended`() = runTest {
        val ended = (repository.end("s1") as Outcome.Success).data
        assertEquals(LiveStatus.ENDED, ended.status)
        assertEquals(LiveEndReason.HOST, ended.endReason)
        val live = (repository.live("s1") as Outcome.Success).data
        assertNull(live.endReason)
        assertEquals("Lives on VYRA aren't recorded.", live.recordingNotice)
    }

    @Test fun `a new live is sent trimmed with its audience`() = runTest {
        repository.create("  Cooking ugali ", LiveAudience.FOLLOWERS, chatEnabled = false, community = null, startsAt = null)
        assertEquals(NewLiveDto("Cooking ugali", "followers", false), api.created)
    }

    @Test fun `only this live's events arrive, with full avatar links`() = runTest(UnconfinedTestDispatcher()) {
        val received = mutableListOf<LiveUpdate>()
        val job = launch { repository.updates("s1").take(2).toList(received) }
        socket.live.emit(LiveEvent.Removed("other"))
        socket.live.emit(LiveEvent.Comment(comment(3)))
        socket.live.emit(LiveEvent.Removed("s1"))
        job.join()
        val commented = received[0] as LiveUpdate.Commented
        assertEquals("http://localhost:8000/media/avatars/a.jpg", commented.comment.author.avatarUrl)
        assertEquals(LiveUpdate.Removed, received[1])
    }
}
