package com.vyra.core.data

import com.squareup.moshi.Moshi
import com.vyra.core.common.AppConfig
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.database.AccountDao
import com.vyra.core.database.AccountEntity
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.AttachmentDto
import com.vyra.core.network.ChatApi
import com.vyra.core.network.CallEvent
import com.vyra.core.network.ChatEvent
import com.vyra.core.network.ChatSocket
import com.vyra.core.network.LiveEvent
import com.vyra.core.network.ConnectionLost
import com.vyra.core.network.ConversationDto
import com.vyra.core.network.GroupNameDto
import com.vyra.core.network.MemberDto
import com.vyra.core.network.MessageDto
import com.vyra.core.network.NetworkMonitor
import com.vyra.core.network.MessageReactionDto
import com.vyra.core.network.NewChatDto
import com.vyra.core.network.NewGroupDto
import com.vyra.core.network.NewMembersDto
import com.vyra.core.network.NewMessageDto
import com.vyra.core.network.PageDto
import com.vyra.core.network.ReactionDto
import com.vyra.core.network.UserDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.RequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private val me = UserDto("me", "me", "Me", null, false)
private val ben = UserDto("ben", "ben", "Ben", "/media/ben.jpg", false)

private fun time(minute: Int) = "2026-12-09T09:%02d:00Z".format(minute)

private fun message(
    id: String,
    minute: Int,
    sender: UserDto = ben,
    clientId: String = "",
    chat: String = "c1",
    attachment: AttachmentDto? = null,
) = MessageDto(id, chat, clientId, sender, "text", "text $id", attachment, null, null, null, emptyList(), false, time(minute))

private fun chat(id: String, minute: Int, unread: Int = 0, last: MessageDto? = null) = ConversationDto(
    id, "direct", "", listOf(MemberDto(me, "active", null), MemberDto(ben, "active", null)),
    "active", false, unread, last, time(minute), time(0),
)

private fun group(id: String, title: String, added: List<String> = emptyList()) = ConversationDto(
    id, "group", title,
    listOf(MemberDto(me, "active", null, "admin"), MemberDto(ben, "active", null, "admin")) +
        added.map { MemberDto(UserDto(it, it, it, null, false), "active", null) },
    "active", false, 0, null, time(5), time(0), myRole = "admin",
)

private class FakeChatApi : ChatApi {
    var inbox: suspend () -> PageDto<ConversationDto> = { PageDto(null, listOf(chat("c1", 1), chat("c2", 0))) }
    var messages: suspend (String) -> PageDto<MessageDto> = { PageDto(null, emptyList()) }
    var onSend: suspend (NewMessageDto) -> Unit = {}
    val sent = mutableListOf<NewMessageDto>()
    var uploads = 0
    val uploaded = mutableListOf<RequestBody>()
    val removed = mutableListOf<String>()
    var refreshes = 0

    override suspend fun conversations(path: String) = if ("requests" in path) {
        PageDto(null, emptyList())
    } else {
        refreshes++
        inbox()
    }
    override suspend fun conversation(id: String) = inbox().results.firstOrNull { it.id == id } ?: chat(id, 1)
    override suspend fun start(body: NewChatDto) = chat("c1", 1)
    override suspend fun createGroup(body: NewGroupDto) = chat("g", 1)
    override suspend fun rename(id: String, body: GroupNameDto) = group(id, body.title)
    override suspend fun addMembers(id: String, body: NewMembersDto) = group(id, "Team", body.usernames)
    override suspend fun removeMember(id: String, username: String) {
        removed += username
    }
    override suspend fun messages(path: String) = messages.invoke(path)
    override suspend fun send(id: String, body: NewMessageDto): MessageDto {
        sent += body
        onSend(body)
        return message("s-${body.body}", 30 + sent.size, me, body.clientId, id)
    }
    override suspend fun upload(body: RequestBody): AttachmentDto {
        uploads++
        uploaded += body
        return AttachmentDto("a$uploads", "image", "/api/v1/messages/attachments/a/", "", 10, 20, "ready")
    }
    override suspend fun markRead(id: String) = Unit
    override suspend fun accept(id: String) = Unit
    override suspend fun decline(id: String) = Unit
    override suspend fun leave(id: String) = Unit
    override suspend fun mute(id: String) = Unit
    override suspend fun unmute(id: String) = Unit
    override suspend fun react(messageId: String, body: ReactionDto): Unit = throw IOException()
    override suspend fun unreact(messageId: String) = Unit
    override suspend fun unsend(messageId: String) = Unit
    override suspend fun hide(messageId: String) = Unit
}

private class FakeSocket : ChatSocket {
    var connection = Channel<ChatEvent>(Channel.UNLIMITED)
    var attempts = 0
    override fun events(): Flow<ChatEvent> = flow {
        attempts++
        connection = Channel(Channel.UNLIMITED)
        for (event in connection) emit(event)
    }
    override val liveEvents: Flow<LiveEvent> = emptyFlow()
    override fun sendTyping(conversationId: String, isTyping: Boolean) = Unit
    override val callEvents: Flow<CallEvent> = emptyFlow()
    override fun sendCallSignal(callId: String, to: String, signal: String, payload: Map<String, Any?>) = false
}

private object Online : NetworkMonitor {
    override val online = MutableStateFlow(true)
}

private object Me : AccountDao {
    private val account = AccountEntity("me", "me", "", true, "Me", null, false, "", "", "", false, 0, 0, 0)
    override fun observe(): Flow<AccountEntity?> = flowOf(account)
    override suspend fun insert(account: AccountEntity) = Unit
    override suspend fun clear() = Unit
}

private object Photos : PhotoEncoder {
    override suspend fun encode(uri: String, maxSide: Int) = ByteArray(1).takeIf { uri != "broken" }
}

private object Videos : VideoReader {
    override fun isVideo(uri: String) = false
    override suspend fun read(uri: String): LocalVideo? = null
}

private class Documents : DocumentReader {
    val forgotten = mutableListOf<String>()
    override suspend fun read(uri: String, mimeType: String?) = when (uri) {
        "broken" -> null
        "huge.pdf" -> LocalDocument("huge.pdf", "application/pdf", 30L * 1024 * 1024) { ByteArray(0).inputStream() }
        "app.apk" -> LocalDocument("app.apk", "application/vnd.android.package-archive", 10) { ByteArray(0).inputStream() }
        else -> LocalDocument(uri.substringAfterLast('/'), mimeType ?: "application/pdf", 3) { ByteArray(3).inputStream() }
    }
    override fun newRecording() = java.io.File("voice.m4a")
    override fun forget(uri: String) {
        forgotten += uri
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ChatRepositoryTest {
    private val api = FakeChatApi()
    private val socket = FakeSocket()
    private val documents = Documents()

    private fun TestScope.repository() = DefaultChatRepository(
        api, socket, ApiCaller(Moshi.Builder().build()), Me, Photos, Videos, documents, FakeTray(),
        AppConfig("https://vyra.test/", "1", "", false),
        CoroutineScope(backgroundScope.coroutineContext + SupervisorJob()),
        Online,
    )

    private suspend fun ChatRepository.texts(id: String = "c1") = thread(id).first().messages.map { it.text }
    private suspend fun ChatRepository.inbox() = chats(ChatBox.INBOX).first().chats

    private fun TestScope.connect(chats: ChatRepository) {
        backgroundScope.launch { chats.stayConnected() }
        runCurrent()
        socket.connection.trySend(ChatEvent.Connected)
        runCurrent()
    }

    @Test fun `a message shows at once and only once, however often the server mentions it`() = runTest {
        val chats = repository()
        connect(chats)
        chats.open("c1")
        val answer = CompletableDeferred<Unit>()
        api.onSend = { answer.await() }
        chats.send("c1", " Hi ")
        val waiting = chats.thread("c1").first().messages.single()
        assertFalse(waiting.isSent)
        runCurrent()
        // The event can be faster than the answer.
        socket.connection.trySend(ChatEvent.NewMessage(message("s-Hi", 31, me, api.sent.single().clientId)))
        runCurrent()
        answer.complete(Unit)
        runCurrent()
        val sent = chats.thread("c1").first().messages.single()
        assertTrue(sent.isSent)
        assertEquals(waiting.key, sent.key)
        assertEquals("text s-Hi", chats.inbox().first().lastMessage?.text)
        assertEquals(0, chats.inbox().first().unread)
    }

    @Test fun `messages arrive in the order they were written`() = runTest {
        val chats = repository()
        chats.open("c1")
        val first = CompletableDeferred<Unit>()
        api.onSend = { if (it.body == "one") first.await() }
        chats.send("c1", "one")
        chats.send("c1", "two")
        runCurrent()
        assertEquals(listOf("one"), api.sent.map { it.body })
        first.complete(Unit)
        runCurrent()
        assertEquals(listOf("one", "two"), api.sent.map { it.body })
    }

    @Test fun `trying again uses the same id and doesn't upload twice`() = runTest {
        val chats = repository()
        chats.open("c1")
        api.onSend = { throw IOException() }
        chats.send("c1", "", file = ChatFile("photo", AttachmentKind.PHOTO))
        runCurrent()
        val failed = chats.thread("c1").first().messages.single()
        assertEquals(SendFailure.Refused(AppError.Offline), failed.failure)
        api.onSend = {}
        chats.retry(failed)
        runCurrent()
        assertTrue(chats.thread("c1").first().messages.single().isSent)
        assertEquals(1, api.uploads)
        assertEquals(1, api.sent.distinct().size)
    }

    @Test fun `a photo that can't be read is never sent and can be removed`() = runTest {
        val chats = repository()
        chats.open("c1")
        chats.send("c1", "", file = ChatFile("broken", AttachmentKind.PHOTO))
        runCurrent()
        val failed = chats.thread("c1").first().messages.single()
        assertEquals(SendFailure.UnreadablePhoto, failed.failure)
        chats.discard(failed)
        assertEquals(emptyList<String>(), chats.texts())
        assertEquals(0, api.sent.size)
    }

    @Test fun `a voice note is uploaded as one, and the recording is deleted once the server has it`() = runTest {
        val chats = repository()
        chats.open("c1")
        chats.send("c1", "", file = ChatFile("file:///cache/voice/v.m4a", AttachmentKind.VOICE, seconds = 4.2))
        runCurrent()
        assertTrue(chats.thread("c1").first().messages.single().isSent)
        val form = okio.Buffer().also { api.uploaded.single().writeTo(it) }.readUtf8()
        assertTrue("name=\"kind\"" in form && "voice" in form)
        assertTrue("name=\"duration_seconds\"" in form && "4.2" in form)
        assertTrue("audio/mp4" in form)
        assertEquals(listOf("file:///cache/voice/v.m4a"), documents.forgotten)
    }

    @Test fun `files the server would refuse are stopped before uploading`() = runTest {
        val chats = repository()
        chats.open("c1")
        chats.send("c1", "", file = ChatFile("huge.pdf", AttachmentKind.FILE, name = "huge.pdf"))
        chats.send("c1", "", file = ChatFile("app.apk", AttachmentKind.FILE, name = "app.apk"))
        runCurrent()
        val failures = chats.thread("c1").first().messages.map { it.failure }
        assertEquals(
            setOf(SendFailure.BadFile(FileProblem.TOO_LARGE), SendFailure.BadFile(FileProblem.FORMAT)),
            failures.toSet(),
        )
        assertEquals(0, api.uploads)
    }

    @Test fun `a document keeps its name`() = runTest {
        val chats = repository()
        chats.open("c1")
        chats.send("c1", "", file = ChatFile("content://docs/Plan.pdf", AttachmentKind.FILE, name = "Plan.pdf"))
        runCurrent()
        val form = okio.Buffer().also { api.uploaded.single().writeTo(it) }.readUtf8()
        assertTrue("filename=\"Plan.pdf\"" in form)
    }

    @Test fun `admins rename groups and add and remove people`() = runTest {
        val chats = repository()
        api.inbox = { PageDto(null, listOf(group("g", "Old"))) }
        chats.refresh(ChatBox.INBOX)
        chats.open("g")
        assertTrue(chats.thread("g").first().chat!!.amAdmin)
        assertEquals(Outcome.Success(Unit), chats.rename("g", "  New  "))
        assertEquals("New", chats.inbox().single().title)
        assertEquals("New", chats.thread("g").first().chat?.title)
        chats.addPeople("g", listOf("cleo"))
        assertEquals(listOf("ben", "cleo"), chats.thread("g").first().chat?.others?.map { it.user.username })
        assertEquals(listOf(true, false), chats.thread("g").first().chat?.others?.map { it.isAdmin })
        chats.removePerson("g", "cleo")
        assertEquals(listOf("cleo"), api.removed)
    }

    @Test fun `new messages count as unread once and move their chat up`() = runTest {
        val chats = repository()
        connect(chats)
        repeat(2) { socket.connection.trySend(ChatEvent.NewMessage(message("m1", 10, chat = "c2"))) }
        runCurrent()
        assertEquals(listOf("c2", "c1"), chats.inbox().map { it.id })
        assertEquals(1, chats.inbox().first().unread)
        assertEquals(1, chats.unread.first())
        chats.setMuted("c2", true)
        assertEquals(0, chats.unread.first())
        chats.setMuted("c2", false)
        chats.markRead("c2")
        assertEquals(0, chats.unread.first())
    }

    @Test fun `a message in an unknown chat loads the lists`() = runTest {
        val chats = repository()
        connect(chats)
        val before = api.refreshes
        socket.connection.trySend(ChatEvent.NewMessage(message("m1", 10, chat = "new")))
        runCurrent()
        assertEquals(before + 1, api.refreshes)
    }

    @Test fun `loading again keeps what arrived meanwhile and older pages, and drops deleted messages`() = runTest {
        val chats = repository()
        connect(chats)
        api.messages = { path ->
            if ("cursor" in path) {
                PageDto(null, listOf(message("1", 1)))
            } else {
                PageDto("https://x/api/v1/m/?cursor=1", listOf(message("4", 4), message("3", 3), message("2", 2)))
            }
        }
        chats.open("c1")
        chats.loadOlder("c1")
        assertEquals(listOf("4", "3", "2", "1").map { "text $it" }, chats.texts())

        val answer = CompletableDeferred<PageDto<MessageDto>>()
        api.messages = { answer.await() }
        val loading = launch { chats.open("c1") }
        runCurrent()
        socket.connection.trySend(ChatEvent.NewMessage(message("5", 5)))
        runCurrent()
        answer.complete(PageDto("https://x/api/v1/m/?cursor=1", listOf(message("4", 4), message("2", 2))))
        loading.join()
        assertEquals(listOf("5", "4", "2", "1").map { "text $it" }, chats.texts())
        assertFalse(chats.thread("c1").first().hasMore)
    }

    @Test fun `after a long time away there is no gap in the messages`() = runTest {
        val chats = repository()
        api.messages = { PageDto(null, listOf(message("1", 1))) }
        chats.open("c1")
        api.messages = { PageDto("https://x/api/v1/m/?cursor=1", listOf(message("9", 9), message("8", 8))) }
        chats.open("c1")
        assertEquals(listOf("text 9", "text 8"), chats.texts())
        assertTrue(chats.thread("c1").first().hasMore)
    }

    @Test fun `an expired token is renewed before connecting again`() = runTest {
        val chats = repository()
        connect(chats)
        val before = api.refreshes
        socket.connection.close(ConnectionLost(refused = true))
        advanceTimeBy(1_100)
        assertEquals(before + 1, api.refreshes)
        assertEquals(2, socket.attempts)
        socket.connection.close(ConnectionLost(refused = false))
        advanceTimeBy(1_100)
        assertEquals("waits longer each time", 2, socket.attempts)
        advanceTimeBy(1_000)
        assertEquals(3, socket.attempts)
        assertEquals(before + 1, api.refreshes)
    }

    @Test fun `typing ends with a message or by itself`() = runTest {
        val chats = repository()
        connect(chats)
        chats.open("c1")
        suspend fun typing() = chats.thread("c1").first().typing.map { it.username }
        socket.connection.trySend(ChatEvent.Typing("c1", "ben", true))
        runCurrent()
        assertEquals(listOf("ben"), typing())
        advanceTimeBy(6_100)
        assertEquals(emptyList<String>(), typing())
        socket.connection.trySend(ChatEvent.Typing("c1", "ben", true))
        socket.connection.trySend(ChatEvent.NewMessage(message("1", 1)))
        runCurrent()
        assertEquals(emptyList<String>(), typing())
    }

    @Test fun `a refused reaction goes back, and an unsent message is emptied everywhere`() = runTest {
        val chats = repository()
        api.inbox = { PageDto(null, listOf(chat("c1", 1, last = message("1", 1)))) }
        api.messages = { PageDto(null, listOf(message("1", 1))) }
        connect(chats)
        chats.open("c1")
        socket.connection.trySend(ChatEvent.Reactions("c1", "1", listOf(MessageReactionDto("ben", "🔥"))))
        runCurrent()
        assertTrue(chats.react(chats.thread("c1").first().messages.single(), "❤️") is Outcome.Failure)
        val message = chats.thread("c1").first().messages.single()
        assertEquals(mapOf("ben" to "🔥"), message.reactions)
        assertNull(message.myReaction)
        api.inbox = { throw IOException() }
        socket.connection.trySend(ChatEvent.Unsent("c1", "1"))
        runCurrent()
        assertTrue(chats.thread("c1").first().messages.single().run { isUnsent && text.isEmpty() })
        assertEquals("", chats.inbox().single().lastMessage?.text)
    }

    @Test fun `addresses in events are completed with our server`() = runTest {
        val chats = repository()
        connect(chats)
        chats.open("c1")
        val photo = AttachmentDto("a", "image", "/api/v1/messages/attachments/a/", "", 10, 20, "ready")
        socket.connection.trySend(ChatEvent.NewMessage(message("1", 1, attachment = photo)))
        runCurrent()
        val message = chats.thread("c1").first().messages.single()
        assertEquals("https://vyra.test/api/v1/messages/attachments/a/", message.attachment?.url)
        assertEquals("https://vyra.test/media/ben.jpg", message.sender?.avatarUrl)
    }

    @Test fun `nothing is left after signing out, not even late answers`() = runTest {
        val chats = repository()
        connect(chats)
        chats.open("c1")
        val answer = CompletableDeferred<PageDto<ConversationDto>>()
        api.inbox = { answer.await() }
        val late = launch { chats.refresh(ChatBox.INBOX) }
        api.onSend = { throw IOException() }
        chats.send("c1", "secret")
        runCurrent()
        assertNotNull(chats.thread("c1").first().messages.single().failure)
        chats.clear()
        answer.complete(PageDto(null, listOf(chat("c1", 1))))
        late.join()
        assertEquals(emptyList<Chat>(), chats.inbox())
        assertEquals(ChatThread(), chats.thread("c1").first())
    }
}
