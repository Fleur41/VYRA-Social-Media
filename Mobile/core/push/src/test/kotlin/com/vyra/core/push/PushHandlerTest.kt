package com.vyra.core.push

import android.app.Application
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.paging.PagingData
import com.vyra.core.common.Outcome
import com.vyra.core.data.AppNotification
import com.vyra.core.data.Destination
import com.vyra.core.data.NotificationRepository
import com.vyra.core.data.PushRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PushHandlerTest {
    private val context = RuntimeEnvironment.getApplication()
    private val system = context.getSystemService(NotificationManager::class.java)
    private val push = FakePush()
    private val notifications = FakeNotifications()
    private val tray = AndroidNotificationTray(context)
    private val handler = PushHandler(push, notifications, tray)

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

    @Test fun `nothing shows after signing out, for calls, or while the app is open`() = runTest {
        handler.handle(mapOf("type" to "call", "body" to "Incoming call"), isAppVisible = false)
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
}
