package com.vyra.feature.live

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Account
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.Community
import com.vyra.core.data.CommunityRepository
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
import java.lang.reflect.Proxy
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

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

    override fun onAir(community: String?): Flow<PagingData<Live>> = emptyFlow()
    override fun comingUp(community: String?): Flow<PagingData<Live>> = emptyFlow()
    var liveError: AppError? = null
    override suspend fun live(id: String): Outcome<Live> = liveError?.let { Outcome.Failure(it) } ?: Outcome.Success(current)
    override suspend fun create(title: String, audience: LiveAudience, chatEnabled: Boolean, community: String?, startsAt: Instant?) =
        Outcome.Success(live(LiveStatus.SCHEDULED)).also { calls += "create $audience $community $startsAt" }
    override suspend fun reschedule(id: String, startsAt: Instant) = Outcome.Success(current.copy(scheduledFor = startsAt))
    var reminderError: AppError? = null
    override suspend fun setReminder(id: String, on: Boolean): Outcome<Live> =
        reminderError?.let { Outcome.Failure(it) } ?: Outcome.Success(current.copy(hasReminder = on))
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

/** Only the list for choosing one is used. */
private val NoCommunities = Proxy.newProxyInstance(
    CommunityRepository::class.java.classLoader, arrayOf(CommunityRepository::class.java),
) { _, method, _ -> if (method.name == "mine") emptyFlow<PagingData<Community>>() else error(method.name) } as CommunityRepository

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

    @Test fun `leaving a planned live keeps it, and it can be moved or cancelled`() {
        lives.current = live(LiveStatus.SCHEDULED).copy(scheduledFor = Instant.parse("2027-01-05T06:00:00Z"))
        val viewModel = room(me = "u1")
        var left = 0
        viewModel.cancelSetup { left++ }
        assertEquals(1, left)
        assertTrue(lives.calls.isEmpty())
        val moved = Instant.parse("2027-01-06T06:00:00Z")
        viewModel.reschedule(moved)
        assertEquals(moved, viewModel.state.value.live?.scheduledFor)
        assertFalse(viewModel.state.value.changing)
        viewModel.cancelPlan { left++ }
        assertEquals(2, left)
        assertEquals(listOf("cancel"), lives.calls)
    }

    @Test fun `a viewer waiting for a planned live joins when it starts`() = runTest {
        lives.current = live(LiveStatus.SCHEDULED)
        val viewModel = room()
        assertEquals(RoomPhase.NOT_STARTED, viewModel.state.value.phase)
        lives.liveError = AppError.Offline
        testScheduler.advanceTimeBy(LiveRoomViewModel.VIEWER_POLL_MS + 1)
        assertEquals(RoomPhase.NOT_STARTED, viewModel.state.value.phase)
        lives.liveError = null
        lives.current = live()
        testScheduler.advanceTimeBy(LiveRoomViewModel.VIEWER_POLL_MS + 1)
        assertEquals(RoomPhase.ON_AIR, viewModel.state.value.phase)
        assertEquals(listOf("join"), lives.calls)
        viewModel.viewModelScope.cancel()
    }

    @Test fun `a viewer waiting is told when it's cancelled`() = runTest {
        lives.current = live(LiveStatus.SCHEDULED)
        val viewModel = room()
        lives.liveError = AppError.Api(404, "not_found", "Live not found.")
        testScheduler.advanceTimeBy(LiveRoomViewModel.VIEWER_POLL_MS + 1)
        assertEquals(RoomPhase.CANCELLED, viewModel.state.value.phase)
    }

    @Test fun `a viewer can set and remove a reminder`() {
        lives.current = live(LiveStatus.SCHEDULED).copy(scheduledFor = Instant.parse("2027-01-05T06:00:00Z"))
        val viewModel = room()
        viewModel.setReminder(true)
        assertEquals(true, viewModel.state.value.live?.hasReminder)
        lives.reminderError = AppError.Offline
        viewModel.setReminder(false)
        assertEquals(true, viewModel.state.value.live?.hasReminder)
        assertEquals(AppError.Offline, viewModel.state.value.error)
        lives.reminderError = null
        viewModel.setReminder(false)
        assertEquals(false, viewModel.state.value.live?.hasReminder)
        assertEquals(null, viewModel.state.value.error)
    }

    private fun goLive(community: LiveCommunity? = null) = GoLiveViewModel(
        community, lives, NoCommunities, Clock.fixed(Instant.parse("2027-01-05T06:00:00Z"), ZoneId.of("Africa/Nairobi")),
    )

    @Test fun `a planned live needs a time that's still to come`() {
        val viewModel = goLive()
        viewModel.onTitle("Q&A")
        assertTrue(viewModel.state.value.canCreate)
        viewModel.onLater(true)
        assertFalse(viewModel.state.value.canCreate)
        // It's 9:00 in Nairobi.
        viewModel.onWhen(LocalDate.of(2027, 1, 5), LocalTime.of(8, 0))
        assertTrue(viewModel.state.value.tooEarly)
        assertFalse(viewModel.state.value.canCreate)
        viewModel.onWhen(LocalDate.of(2027, 1, 5), LocalTime.of(10, 0))
        viewModel.create()
        // Going back to now forgets the time.
        viewModel.onLater(false)
        viewModel.create()
        assertEquals(listOf("create PUBLIC null 2027-01-05T07:00:00Z", "create PUBLIC null null"), lives.calls)
    }

    @Test fun `a community live needs its community, and only sends it for members`() {
        val viewModel = goLive()
        viewModel.onTitle("Q&A")
        viewModel.onAudience(LiveAudience.COMMUNITY)
        assertFalse(viewModel.state.value.canCreate)
        val fromPage = goLive(LiveCommunity("makers", "Makers"))
        fromPage.onTitle("Q&A")
        fromPage.create()
        fromPage.onAudience(LiveAudience.FOLLOWERS)
        fromPage.create()
        assertEquals(listOf("create COMMUNITY makers null", "create FOLLOWERS null null"), lives.calls)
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
