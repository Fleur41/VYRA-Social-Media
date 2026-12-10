package com.vyra.feature.live

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Account
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.Live
import com.vyra.core.data.LiveAudience
import com.vyra.core.data.LiveComment
import com.vyra.core.data.LiveEndReason
import com.vyra.core.data.LivePass
import com.vyra.core.data.LiveRepository
import com.vyra.core.data.LiveStatus
import com.vyra.core.data.LiveUpdate
import com.vyra.core.data.ProfileChanges
import com.vyra.core.data.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

private val amina = User("u1", "amina", "Amina", null, false)

private fun live(status: LiveStatus = LiveStatus.LIVE, host: User = amina) = Live(
    "s1", host, "Cooking ugali", LiveAudience.PUBLIC, null, status, null, Instant.EPOCH,
    if (status == LiveStatus.ENDED) LiveEndReason.HOST else null, true, 3, 5, "Not recorded.",
)

private fun comment(id: String, second: Long) = LiveComment(id, amina, "Hi $id", Instant.ofEpochSecond(second))

private class FakeLives : LiveRepository {
    var current = live()
    var joinError: AppError? = null
    val updates = MutableSharedFlow<LiveUpdate>(extraBufferCapacity = 16)
    val calls = mutableListOf<String>()

    override fun onAir(): Flow<PagingData<Live>> = emptyFlow()
    override fun comingUp(): Flow<PagingData<Live>> = emptyFlow()
    override suspend fun live(id: String) = Outcome.Success(current)
    override suspend fun create(title: String, audience: LiveAudience, chatEnabled: Boolean) = Outcome.Success(live(LiveStatus.SCHEDULED))
    override suspend fun cancel(id: String) = Outcome.Success(Unit).also { calls += "cancel" }
    override suspend fun start(id: String) = Outcome.Success(LivePass(current, "ws://x", "t")).also { calls += "start" }
    override suspend fun end(id: String) = Outcome.Success(live(LiveStatus.ENDED)).also { calls += "end" }
    override suspend fun setChat(id: String, enabled: Boolean) = Outcome.Success(current.copy(chatEnabled = enabled))
    override suspend fun join(id: String): Outcome<LivePass> =
        joinError?.let { Outcome.Failure(it) } ?: Outcome.Success(LivePass(current, "ws://x", "t")).also { calls += "join" }
    override suspend fun leave(id: String) = Outcome.Success(Unit).also { calls += "leave" }
    override fun viewers(id: String): Flow<PagingData<User>> = emptyFlow()
    override suspend fun removeViewer(id: String, username: String) = Outcome.Success(Unit)
    override suspend fun comments(id: String) = Outcome.Success(listOf(comment("a", 1)))
    override suspend fun comment(id: String, body: String) = Outcome.Success(comment("mine", 5))
    override suspend fun deleteComment(commentId: String) = Outcome.Success(Unit)
    override fun updates(id: String): Flow<LiveUpdate> = updates
}

private class FakeMedia : LiveMedia {
    override val state = MutableStateFlow(MediaState.IDLE)
    override val hasVideo: StateFlow<Boolean> = MutableStateFlow(false)
    var published: Boolean? = null
    var released = false
    var fail = false

    override suspend fun connect(url: String, token: String, publish: Boolean) {
        if (fail) error("unreachable")
        published = publish
        state.value = MediaState.CONNECTED
    }
    override suspend fun setMicrophone(on: Boolean) = Unit
    override fun switchCamera() = Unit
    override fun release() {
        released = true
    }

    @Composable override fun Video(modifier: Modifier) = Unit
}

private class FakeAccounts(id: String) : AccountRepository {
    override val account = flowOf(Account(id, "me", "me@example.com", true, "Me", null, false, "", "", "", false, 0, 0, 0))
    override suspend fun refresh() = Outcome.Success(Unit)
    override suspend fun update(changes: ProfileChanges) = Outcome.Success(Unit)
    override suspend fun setPhoto(jpeg: ByteArray) = Outcome.Success(Unit)
    override suspend fun removePhoto() = Outcome.Success(Unit)
}

@OptIn(ExperimentalCoroutinesApi::class)
class LiveViewModelsTest {
    private val lives = FakeLives()
    private val media = FakeMedia()
    private val appScope = TestScope(UnconfinedTestDispatcher())

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private fun room(me: String = "u2") = LiveRoomViewModel("s1", lives, FakeAccounts(me), { media }, appScope)

    @Test fun `a viewer joins, watches without publishing and gets the chat`() {
        val viewModel = room()
        assertEquals(RoomPhase.ON_AIR, viewModel.state.value.phase)
        assertEquals(false, media.published)
        assertEquals(listOf("a"), viewModel.state.value.comments.map { it.id })
        assertFalse(viewModel.state.value.noticeShown)
    }

    @Test fun `the host waits for the camera, then publishes`() {
        val viewModel = room(me = "u1")
        assertEquals(RoomPhase.READY, viewModel.state.value.phase)
        assertTrue(lives.calls.isEmpty())
        viewModel.connect()
        assertEquals(listOf("start"), lives.calls)
        assertEquals(true, media.published)
        assertEquals(RoomPhase.ON_AIR, viewModel.state.value.phase)
    }

    @Test fun `the host leaving before going on air cancels the live`() {
        lives.current = live(LiveStatus.SCHEDULED)
        var left = false
        room(me = "u1").cancelSetup { left = true }
        assertTrue(left)
        assertEquals(listOf("cancel"), lives.calls)
    }

    @Test fun `comments arrive once and in order`() {
        val viewModel = room()
        lives.updates.tryEmit(LiveUpdate.Commented(comment("b", 3)))
        lives.updates.tryEmit(LiveUpdate.Commented(comment("b", 3)))
        viewModel.onDraft("Hello")
        viewModel.send()
        lives.updates.tryEmit(LiveUpdate.Commented(comment("mine", 5)))
        assertEquals(listOf("a", "b", "mine"), viewModel.state.value.comments.map { it.id })
        assertEquals("", viewModel.state.value.draft)
        lives.updates.tryEmit(LiveUpdate.CommentRemoved("b"))
        assertEquals(listOf("a", "mine"), viewModel.state.value.comments.map { it.id })
    }

    @Test fun `the end and a removal stop the video`() {
        val viewModel = room()
        lives.updates.tryEmit(LiveUpdate.Changed(live(LiveStatus.ENDED)))
        assertEquals(RoomPhase.ENDED, viewModel.state.value.phase)
        assertTrue(media.released)

        val other = room()
        lives.updates.tryEmit(LiveUpdate.Removed)
        assertEquals(RoomPhase.REMOVED, other.state.value.phase)
    }

    @Test fun `a refused join that turns out to be the end says it ended`() {
        lives.joinError = AppError.Api(409, "conflict", "This live has ended.")
        lives.current = live()
        val viewModel = LiveRoomViewModel("s1", object : LiveRepository by lives {
            private var asked = 0
            override suspend fun live(id: String) = Outcome.Success(if (asked++ == 0) live() else live(LiveStatus.ENDED))
        }, FakeAccounts("u2"), { media }, appScope)
        assertEquals(RoomPhase.ENDED, viewModel.state.value.phase)
    }

    @Test fun `the video failing to connect can be tried again`() {
        media.fail = true
        val viewModel = room()
        assertEquals(RoomPhase.FAILED, viewModel.state.value.phase)
        media.fail = false
        viewModel.connect()
        assertEquals(RoomPhase.ON_AIR, viewModel.state.value.phase)
    }

    @Test fun `a viewer's leaving reaches the server after the screen closes`() {
        val viewModel = room()
        val clear = androidx.lifecycle.ViewModel::class.java.getDeclaredMethod("onCleared").apply { isAccessible = true }
        clear.invoke(viewModel)
        assertTrue("leave" in lives.calls)
        assertTrue(media.released)
    }
}
