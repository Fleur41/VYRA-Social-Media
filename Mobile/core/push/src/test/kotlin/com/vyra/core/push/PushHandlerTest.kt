package com.vyra.core.push

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.text.format.DateFormat
import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AppNotification
import com.vyra.core.data.Call
import com.vyra.core.data.CallPerson
import com.vyra.core.data.CallRepository
import com.vyra.core.data.CallSignal
import com.vyra.core.data.CallStatus
import com.vyra.core.data.CallerState
import com.vyra.core.data.Destination
import com.vyra.core.data.IceConfig
import com.vyra.core.data.NotificationRepository
import com.vyra.core.data.PushRepository
import com.vyra.core.data.SignalKind
import com.vyra.core.data.User
import java.time.Instant
import java.util.Date
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val CHAT = "9535fb20-51e8-4f1a-ba94-daf6088d7dd7"
private const val OTHER = "413794db-4c15-4841-a7e8-2af07f453bbf"

private class FakePush(var ready: Boolean = true) : PushRepository {
    override val isAvailable = true
    override suspend fun register() = Unit
    override suspend fun mayShow() = ready
    override suspend fun clear() = Unit
}

private class FakeNotifications : NotificationRepository {
    var refreshed = 0
    override val unread = MutableStateFlow(0)
    override suspend fun refreshUnread() = Outcome.Success(Unit).also { refreshed++ }
    override fun notifications(): Flow<PagingData<AppNotification>> = flowOf()
    override suspend fun markRead(id: String) = Outcome.Success(Unit)
    override suspend fun markAllRead() = Outcome.Success(Unit)
    override fun clear() = Unit
}

private val ada = User("u-ada", "ada", "Ada", null, false)

private class FakeCalls : CallRepository {
    var status = CallStatus.RINGING
    var mine = CallerState.INVITED
    var reachable = true
    override val incoming = emptyFlow<Call>()
    override val updates = emptyFlow<Call>()
    override val signals = emptyFlow<CallSignal>()
    override val ongoing = MutableStateFlow<String?>(null)
    override fun setOngoing(callId: String?) {
        ongoing.value = callId
    }
    override fun history(): Flow<PagingData<Call>> = emptyFlow()
    override suspend fun start(chatId: String, video: Boolean) = call(chatId)
    override suspend fun call(id: String): Outcome<Call> = if (!reachable) {
        Outcome.Failure(AppError.Offline)
    } else {
        Outcome.Success(
            Call(id, CHAT, isVideo = true, status, ada, listOf(CallPerson(ada, CallerState.JOINED), CallPerson(User("me", "me", "", null, false), mine))),
        )
    }
    override suspend fun accept(id: String) = call(id)
    override suspend fun decline(id: String) = call(id)
    override suspend fun leave(id: String) = call(id)
    override fun leaveSoon(id: String) = Unit
    override suspend fun iceConfig() = Outcome.Success(IceConfig(emptyList(), false))
    override fun signal(callId: String, to: String, kind: SignalKind, payload: Map<String, Any?>) = true
    override suspend fun me() = "me"
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PushHandlerTest {
    private val context = RuntimeEnvironment.getApplication()
    private val system = context.getSystemService(NotificationManager::class.java)
    private val push = FakePush()
    private val notifications = FakeNotifications()
    private val tray = AndroidNotificationTray(context)
    private val calls = FakeCalls()
    private val handler = PushHandler(push, notifications, tray, calls)
    private val ringing = mapOf(
        "type" to "call", "call_id" to OTHER, "kind" to "audio", "actor" to "ada", "channel" to "calls",
        "title" to "VYRA", "body" to "Incoming voice call from @ada",
    )

    private val message = mapOf(
        "type" to "message", "actor" to "ben", "conversation_id" to CHAT, "channel" to "messages",
        "tag" to "conv-$CHAT", "title" to "VYRA", "body" to "New message from @ben",
    )
    private val like = mapOf(
        "type" to "like", "actor" to "cleo", "notification_id" to OTHER, "post_id" to CHAT, "channel" to "social",
        "title" to "VYRA", "body" to "@cleo liked your post",
    )

    @Before fun setUp() {
        shadowOf(context).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val activity = ComponentName(context, "com.vyra.app.MainActivity")
        shadowOf(context.packageManager).apply {
            addActivityIfNotPresent(activity)
            addIntentFilterForActivity(
                activity, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) },
            )
        }
    }

    private val shown get() = system.activeNotifications.map { it.notification.extras.getCharSequence("android.title").toString() }

    @Test fun `messages from one chat share a notification that opens it`() = runTest {
        handler.handle(message, isAppVisible = false)
        handler.handle(message, isAppVisible = false)
        assertEquals(listOf("New message from @ben"), shown)
        val intent = shadowOf(system.activeNotifications.single().notification.contentIntent).savedIntent
        assertEquals(OpenedNotification(Destination.Chat(CHAT), null), intent.openedNotification())
    }

    @Test @Config(qualifiers = "sw") fun `the text follows the app's language`() = runTest {
        handler.handle(like, isAppVisible = false)
        assertEquals(listOf("@cleo amependa chapisho lako"), shown)
    }

    @Test fun `nothing shows after signing out, or while the app is open`() = runTest {
        handler.handle(ringing, isAppVisible = true)
        handler.handle(like, isAppVisible = true)
        assertEquals(1, notifications.refreshed)
        push.ready = false
        handler.handle(message, isAppVisible = false)
        assertEquals(emptyList<String>(), shown)
    }

    @Test fun `a kind the app doesn't know uses the server's text`() = runTest {
        handler.handle(mapOf("type" to "new_thing", "title" to "Reminder", "body" to "Something new"), isAppVisible = false)
        assertEquals(listOf("Reminder"), shown)
    }

    private fun openedBy(index: Int) =
        shadowOf(system.activeNotifications[index].notification.contentIntent).savedIntent.openedNotification()?.destination

    @Test fun `a live reminder says when, and shows while the app is open`() = runTest {
        val time = DateFormat.getTimeFormat(context).format(Date.from(Instant.parse("2027-01-05T06:00:00Z")))
        val own = mapOf(
            "type" to "live_reminder", "live_session_id" to CHAT, "starts_at" to "2027-01-05T06:00:00+00:00",
            "channel" to "general", "title" to "VYRA", "body" to "Your live starts soon",
        )
        handler.handle(own, isAppVisible = true)
        assertEquals(listOf("Your live starts at $time"), shown)
        assertEquals(Destination.Live(CHAT), openedBy(0))
        tray.clearAll()
        handler.handle(own + ("actor" to "ben"), isAppVisible = false)
        assertEquals(listOf("@ben's live starts at $time"), shown)
        tray.clearAll()
        handler.handle(own - "starts_at", isAppVisible = false)
        assertEquals(listOf("Your live starts soon"), shown)
    }

    @Test fun `other reminders open what they're about`() = runTest {
        handler.handle(
            mapOf("type" to "opportunity_reminder", "opportunity_id" to CHAT, "title" to "Starting soon", "body" to "Hackathon"),
            isAppVisible = true,
        )
        assertEquals(Destination.Opportunity(CHAT), openedBy(0))
        tray.clearAll()
        handler.handle(
            mapOf("type" to "mission_reminder", "enrollment_id" to OTHER, "title" to "Post daily", "body" to "Next step: Film"),
            isAppVisible = false,
        )
        assertEquals(Destination.Mission(OTHER), openedBy(0))
    }

    @Test fun `opening a chat or the list clears only its own notifications`() = runTest {
        handler.handle(message, isAppVisible = false)
        handler.handle(like, isAppVisible = false)
        tray.clearActivity()
        assertEquals(listOf("New message from @ben"), shown)
        tray.clearChat(CHAT)
        assertEquals(emptyList<String>(), shown)
    }

    @Test fun `what other apps send is checked`() {
        fun opened(screen: String, target: String) =
            Intent().putExtra("vyra.screen", screen).putExtra("vyra.target", target).openedNotification()
        assertNull(opened("chat", "../users/ben"))
        assertNull(opened("person", "ben/block"))
        assertNull(opened("settings", ""))
        assertNull(Intent().openedNotification())
        assertEquals(Destination.Person("ben.o"), opened("person", "ben.o")?.destination)
        assertNull(opened("community", "Runners/../x"))
        assertEquals(Destination.Community("night-runners"), opened("community", "night-runners")?.destination)
    }

    @Test fun `a comment in a community opens the post`() = runTest {
        handler.handle(
            mapOf(
                "type" to "community_comment", "actor" to "cleo", "notification_id" to OTHER, "channel" to "social",
                "community" to "Night runners", "community_slug" to "night-runners", "community_post_id" to CHAT,
            ),
            isAppVisible = false,
        )
        val intent = shadowOf(system.activeNotifications.single().notification.contentIntent).savedIntent
        assertEquals(Destination.CommunityPost(CHAT), intent.openedNotification()?.destination)
    }

    @Test fun `a moderator's decision opens the account status`() = runTest {
        handler.handle(mapOf("type" to "moderation", "channel" to "account", "title" to "VYRA", "body" to "x"), isAppVisible = false)
        assertEquals(listOf("There's an update about your account."), shown)
        val intent = shadowOf(system.activeNotifications.single().notification.contentIntent).savedIntent
        assertEquals(Destination.AccountStatus, intent.openedNotification()?.destination)
    }

    @Test fun `a call rings over the lock screen until it stops ringing`() = runTest {
        handler.handle(ringing, isAppVisible = false)
        val call = system.activeNotifications.single().notification
        assertEquals(Notification.CATEGORY_CALL, call.category)
        assertEquals("Ada", call.extras.getCharSequence("android.title").toString())
        assertNotNull(call.fullScreenIntent)
        assertEquals(2, call.actions.size)
        assertTrue(call.flags and Notification.FLAG_INSISTENT != 0)

        handler.handle(mapOf("type" to "call_ringing_stopped", "call_id" to OTHER, "title" to "VYRA", "body" to ""), isAppVisible = false)
        assertEquals(emptyList<String>(), shown)
    }

    @Test fun `a late push, or one during another call, doesn't ring`() = runTest {
        calls.status = CallStatus.MISSED
        handler.handle(ringing, isAppVisible = false)
        calls.status = CallStatus.RINGING
        calls.mine = CallerState.DECLINED
        handler.handle(ringing, isAppVisible = false)
        calls.mine = CallerState.INVITED
        calls.setOngoing("another")
        handler.handle(ringing, isAppVisible = false)
        assertEquals(emptyList<String>(), shown)

        // Offline, the push itself is trusted: it expires with the ringing.
        calls.setOngoing(null)
        calls.reachable = false
        handler.handle(ringing, isAppVisible = false)
        assertEquals(listOf("ada"), shown)
    }
}
