package com.vyra.core.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.squareup.moshi.Moshi
import com.vyra.core.common.AppConfig
import com.vyra.core.common.TokenStore
import com.vyra.core.common.Tokens
import com.vyra.core.datastore.AppPreferences
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.DeviceDto
import com.vyra.core.network.NewDeviceDto
import com.vyra.core.network.NotificationApi
import com.vyra.core.network.NotificationDto
import com.vyra.core.network.PageDto
import com.vyra.core.network.UnreadCountDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

internal class FakeTray : NotificationTray {
    val cleared = mutableListOf<String>()
    override fun clearChat(chatId: String) {
        cleared += chatId
    }
    override fun clearActivity() {
        cleared += "activity"
    }
    override fun clearCall(callId: String) {
        cleared += "call-$callId"
    }
    override fun clearAll() {
        cleared += "all"
    }
}

private class FakeNotificationApi : NotificationApi {
    val devices = mutableListOf<String>()
    var offline = false
    var unread = 3
    var wait: CompletableDeferred<Unit>? = null

    override suspend fun notifications(path: String) = PageDto<NotificationDto>(null, emptyList())
    override suspend fun unreadCount(): UnreadCountDto {
        val answer = UnreadCountDto(unread)
        wait?.await()
        return answer
    }
    override suspend fun markRead(id: String) {
        unread--
    }
    override suspend fun markAllRead() {
        unread = 0
    }
    override suspend fun registerDevice(body: NewDeviceDto): DeviceDto {
        wait?.await()
        if (offline) throw IOException()
        devices += body.token
        return DeviceDto("d")
    }
}

private class FakePushTokens : PushTokens {
    var number = 1
    var deleting: CompletableDeferred<Unit>? = null
    override val isAvailable = true
    override suspend fun current() = "token-$number"
    override suspend fun delete() {
        deleting?.await()
        number++
    }
}

private class FakeSession : TokenStore {
    override val tokens = MutableStateFlow<Tokens?>(Tokens("a", "r"))
    override suspend fun current() = tokens.value
    override suspend fun save(tokens: Tokens) {
        this.tokens.value = tokens
    }
    override suspend fun replace(old: Tokens, new: Tokens) = true
    override suspend fun clearIf(old: Tokens) = clear()
    override suspend fun clear() {
        tokens.value = null
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PushRepositoryTest {
    @get:Rule val folder = TemporaryFolder()

    private val api = FakeNotificationApi()
    private val tokens = FakePushTokens()
    private val session = FakeSession()
    private val tray = FakeTray()
    private val caller = ApiCaller(Moshi.Builder().build())

    private fun TestScope.repository(): PushRepository {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.root.resolve("p.preferences_pb") }
        val config = AppConfig("https://vyra.test/", "1", "", false)
        return DefaultPushRepository(api, caller, tokens, tray, session, AppPreferences(store), config, backgroundScope)
    }

    @Test fun `nothing shows until the server knows whose phone it is`() = runTest {
        val push = repository()
        api.offline = true
        push.register()
        assertFalse(push.mayShow())
        api.offline = false
        push.register()
        push.register()
        assertTrue(push.mayShow())
        assertEquals(listOf("token-1"), api.devices)
    }

    @Test fun `signing out stops pushes, and the next person gets a new address`() = runTest {
        val push = repository()
        push.register()
        tokens.deleting = CompletableDeferred()
        session.clear()
        push.clear()
        assertFalse(push.mayShow())
        assertEquals(listOf("all"), tray.cleared)

        // Someone else signs in before the old address is gone.
        push.clear()
        session.save(Tokens("b", "r"))
        val registering = launch { push.register() }
        runCurrent()
        assertFalse(push.mayShow())
        tokens.deleting!!.complete(Unit)
        registering.join()
        assertTrue(push.mayShow())
        assertEquals(listOf("token-1", "token-2"), api.devices)
    }

    @Test fun `an answer that arrives after signing out doesn't count for the next person`() = runTest {
        val push = repository()
        api.wait = CompletableDeferred()
        val registering = launch { push.register() }
        runCurrent()
        push.clear()
        api.wait!!.complete(Unit)
        registering.join()
        assertFalse(push.mayShow())
    }

    @Test fun `nobody signed in means no registration`() = runTest {
        session.clear()
        repository().register()
        assertEquals(emptyList<String>(), api.devices)
    }

    @Test fun `an old count doesn't come back after reading everything`() = runTest {
        val notifications = DefaultNotificationRepository(api, caller, tray)
        notifications.refreshUnread()
        assertEquals(3, notifications.unread.value)
        notifications.markRead("n1")
        assertEquals(2, notifications.unread.value)
        api.wait = CompletableDeferred()
        val old = launch { notifications.refreshUnread() }
        runCurrent()
        notifications.markAllRead()
        api.wait!!.complete(Unit)
        old.join()
        assertEquals(0, notifications.unread.value)
        assertEquals(listOf("activity"), tray.cleared)
    }

    @Test fun `each kind opens its screen`() {
        fun of(kind: NotificationKind?) = Destination.of(kind, actor = "ben", postId = "p1", chatId = "c1")
        assertEquals(Destination.Chat("c1"), of(NotificationKind.MESSAGE))
        assertEquals(Destination.Person("ben"), of(NotificationKind.FOLLOW))
        assertEquals(Destination.FollowRequests, of(NotificationKind.FOLLOW_REQUEST))
        assertEquals(Destination.TagReview, of(NotificationKind.TAG_REQUEST))
        assertEquals(Destination.Post("p1"), of(NotificationKind.TAG))
        assertEquals(Destination.Post("p1"), of(NotificationKind.LIKE))
        assertEquals(Destination.Post("p1"), of(NotificationKind.MENTION))
        // About a comment: the post opens with its comments showing.
        assertEquals(Destination.Post("p1", comments = true), of(NotificationKind.COMMENT))
        assertEquals(Destination.Post("p1", comments = true), of(NotificationKind.REPLY))
        assertEquals(Destination.Post("p1", comments = true), of(NotificationKind.COMMENT_LIKE))
        assertEquals(Destination.Post("p1", comments = true), of(NotificationKind.COMMENT_MENTION))
        assertEquals(Destination.Missions, Destination.of(NotificationKind.MISSION_COMPLETED, null, null))
        fun community(kind: NotificationKind, postId: String? = null) =
            Destination.of(kind, actor = "ben", postId = null, community = "runners", communityPostId = postId)
        assertEquals(Destination.JoinRequests("runners"), community(NotificationKind.COMMUNITY_JOIN_REQUEST))
        assertEquals(Destination.Community("runners"), community(NotificationKind.COMMUNITY_JOIN_APPROVED))
        assertEquals(Destination.CommunityPost("cp1"), community(NotificationKind.COMMUNITY_COMMENT, "cp1"))
        assertEquals(Destination.Community("runners"), community(NotificationKind.COMMUNITY_COMMENT))
        assertEquals(
            Destination.Opportunity("o1"),
            Destination.of(NotificationKind.OPPORTUNITY_RESPONSE, "ben", null, opportunityId = "o1"),
        )
    }
}
