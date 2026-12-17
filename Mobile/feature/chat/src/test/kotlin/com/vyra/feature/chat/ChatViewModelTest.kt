package com.vyra.feature.chat

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Account
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.Chat
import com.vyra.core.data.AttachmentKind
import com.vyra.core.data.ChatBox
import com.vyra.core.data.ChatMember
import com.vyra.core.data.FileProblem
import com.vyra.core.data.ChatFile
import com.vyra.core.data.ChatList
import com.vyra.core.data.ChatMessage
import com.vyra.core.data.ChatRepository
import com.vyra.core.data.ChatStatus
import com.vyra.core.data.ChatThread
import com.vyra.core.data.DocumentReader
import com.vyra.core.data.LocalDocument
import com.vyra.core.data.MessageKind
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.User
import com.vyra.core.data.VideoReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.Instant

private val ok = Outcome.Success(Unit)
private val offline = Outcome.Failure(AppError.Offline)

private fun user(name: String) = User(name, name, "", null, false)

private fun chat(status: ChatStatus) = Chat("c1", false, "", emptyList(), status, false, 0, null, Instant.EPOCH)

private fun message(reaction: String? = null) = ChatMessage(
    key = "m1", id = "m1", chatId = "c1", sender = user("ben"), isOwn = false, kind = MessageKind.TEXT, text = "Hi",
    attachment = null, post = null, story = null, quoted = null, reactions = emptyMap(), myReaction = reaction,
    isUnsent = false, createdAt = Instant.EPOCH,
)

private class FakeChats : ChatRepository {
    var result: Outcome<Unit> = ok
    var started: Outcome<String> = Outcome.Success("c1")
    val calls = mutableListOf<String>()
    val sentPosts = mutableListOf<Pair<String, String>>()
    val current = MutableStateFlow(ChatThread(chat(ChatStatus.ACTIVE), isLoaded = true))

    override val unread = flowOf(0)
    override val connections = MutableStateFlow(0)
    override suspend fun stayConnected() = Unit
    override fun chats(box: ChatBox) = flowOf(ChatList())
    override suspend fun refresh(box: ChatBox) = result
    override suspend fun loadMore(box: ChatBox) = result
    override fun thread(chatId: String): Flow<ChatThread> = current
    override suspend fun open(chatId: String) = result.also { calls += "open $chatId" }
    override suspend fun loadOlder(chatId: String) = result
    override suspend fun start(username: String) = started.also { calls += "start $username" }
    override suspend fun createGroup(title: String, usernames: List<String>) = started.also { calls += "group $title $usernames" }
    override suspend fun rename(chatId: String, title: String) = result.also { calls += "rename $title" }
    override suspend fun addPeople(chatId: String, usernames: List<String>) = result.also { calls += "add $usernames" }
    override suspend fun removePerson(chatId: String, username: String) = result.also { calls += "remove $username" }
    override fun send(chatId: String, text: String, quoted: ChatMessage?, file: ChatFile?) {
        calls += "send $text ${quoted?.id} ${file?.kind}"
    }
    override fun retry(message: ChatMessage) = Unit
    override fun discard(message: ChatMessage) = Unit
    override suspend fun sendPost(chatId: String, postId: String, clientId: String) =
        result.also { sentPosts += chatId to clientId }
    override fun setTyping(chatId: String, isTyping: Boolean) {
        calls += "typing $isTyping"
    }
    override suspend fun markRead(chatId: String) = result
    override suspend fun react(message: ChatMessage, emoji: String?) = result.also { calls += "react $emoji" }
    override suspend fun unsend(message: ChatMessage) = result
    override suspend fun hide(message: ChatMessage) = result
    override suspend fun setMuted(chatId: String, muted: Boolean) = result
    override suspend fun answerRequest(chatId: String, accept: Boolean) = result.also { calls += "answer $accept" }
    override suspend fun leave(chatId: String) = result.also { calls += "leave" }
    override fun clear() = Unit
}

/** Only answers what these tests use. */
private inline fun <reified T> stub(crossinline answer: (String) -> Any?): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> answer(method.name) } as T

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {
    private val chats = FakeChats()
    private val people = stub<PeopleRepository> {
        when (it) {
            "block" -> ok.also { chats.calls += "block" }
            "search", "people" -> flowOf(PagingData.empty<User>())
            else -> error(it)
        }
    }
    private val accounts = stub<AccountRepository> { MutableStateFlow<Account?>(null) }
    private val videos = object : VideoReader {
        override fun isVideo(uri: String) = uri.endsWith("mp4")
        override suspend fun read(uri: String) = null
    }

    private val documents = object : DocumentReader {
        override suspend fun read(uri: String, mimeType: String?) = when (uri) {
            "broken" -> null
            "big.pdf" -> LocalDocument("big.pdf", "application/pdf", 26L * 1024 * 1024) { ByteArray(0).inputStream() }
            else -> LocalDocument("Plan.pdf", "application/pdf", 10) { ByteArray(0).inputStream() }
        }
        override fun newRecording() = java.io.File("voice.m4a")
        override fun forget(uri: String) = Unit
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.open(route: ChatRoute = ChatRoute(id = "c1")) = ChatViewModel(route, chats, people, videos, documents).also {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { it.thread.collect { } }
    }

    @Test fun `a username starts the chat once, and a reconnection reloads it`() = runTest {
        chats.started = offline
        val model = open(ChatRoute(username = "ben"))
        assertEquals(AppError.Offline, model.state.value.loadError)
        chats.started = Outcome.Success("c1")
        model.retry()
        assertNull(model.state.value.loadError)
        chats.connections.value++
        assertEquals(listOf("start ben", "start ben", "open c1", "open c1"), chats.calls)
    }

    @Test fun `sending empties the field, and an empty one sends nothing`() = runTest {
        val model = open()
        model.onText("  ")
        model.send()
        model.onText("Hello")
        model.onText("Hello you")
        model.quote(message())
        model.onPicked("x.mp4")
        model.send()
        assertEquals(ChatDraft(), model.draft.value)
        // Typing is told once, not with every letter.
        assertEquals(listOf("open c1", "typing true", "send Hello you m1 VIDEO", "typing false"), chats.calls)
    }

    @Test fun `a document that's too big or unreadable is refused at once`() = runTest {
        val model = open()
        model.onPickedFile("big.pdf")
        assertEquals(FileProblem.TOO_LARGE, model.state.value.fileProblem)
        assertNull(model.draft.value.file)
        model.fileProblemShown()
        model.onPickedFile("broken")
        assertEquals(FileProblem.UNREADABLE, model.state.value.fileProblem)
        model.onPickedFile("content://docs/1")
        assertEquals(ChatFile("content://docs/1", AttachmentKind.FILE, name = "Plan.pdf"), model.draft.value.file)
    }

    @Test fun `a voice note goes on its own, answering the quoted message`() = runTest {
        val model = open()
        model.onText("draft stays")
        model.quote(message())
        model.sendVoice(java.io.File("/cache/voice/v.m4a"), 3.0)
        assertEquals("send  m1 VOICE", chats.calls.last { it.startsWith("send") })
        assertEquals("draft stays", model.draft.value.text)
        assertNull(model.draft.value.quoted)
    }

    @Test fun `group admins rename, remove and leave, and an error is shown`() = runTest {
        val model = ChatDetailsViewModel("c1", chats, people, accounts)
        model.rename("  ")
        model.rename("Trip")
        chats.result = offline
        model.remove(user("ben"))
        assertEquals(AppError.Offline, model.state.value.error)
        assertFalse(model.state.value.changing)
        chats.result = ok
        model.leave()
        assertTrue(model.state.value.closed)
        assertEquals(listOf("open c1", "rename Trip", "remove ben", "leave"), chats.calls)
    }

    @Test fun `muting keeps the details open, blocking closes them`() = runTest {
        val model = ChatDetailsViewModel("c1", chats, people, accounts)
        model.setMuted(true)
        assertFalse(model.state.value.closed)
        model.block(user("ben"))
        assertTrue(model.state.value.closed)
        assertEquals(listOf("open c1", "block"), chats.calls)
    }

    @Test fun `adding people stops at the group's limit`() = runTest {
        val members = (1..61).map { ChatMember(user("u$it"), null) }
        chats.current.value = ChatThread(chat(ChatStatus.ACTIVE).copy(isGroup = true, others = members), isLoaded = true)
        val model = AddPeopleViewModel("c1", chats, people, accounts)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.thread.collect { } }
        model.toggle(user("a"))
        model.toggle(user("b"))
        model.toggle(user("c"))
        assertEquals(listOf("a", "b"), model.state.value.chosen.map { it.username })
        model.add()
        assertTrue(model.state.value.done)
        assertEquals("add [a, b]", chats.calls.last())
    }

    @Test fun `the same reaction again takes it back`() = runTest {
        val model = open()
        model.react(message(), "🔥")
        model.react(message(reaction = "🔥"), "🔥")
        assertEquals(listOf("react 🔥", "react null"), chats.calls.drop(1))
    }

    @Test fun `declining closes the chat only if it worked`() = runTest {
        val model = open()
        chats.result = offline
        model.decline()
        assertFalse(model.state.value.closed)
        assertEquals(AppError.Offline, model.state.value.actionError)
        chats.result = ok
        model.accept()
        assertFalse(model.state.value.closed)
        model.decline()
        assertTrue(model.state.value.closed)
    }

    @Test fun `blocking from a request also removes the request`() = runTest {
        chats.current.value = ChatThread(chat(ChatStatus.REQUEST), isLoaded = true)
        val model = open()
        model.block(user("ben"))
        assertEquals(listOf("block", "answer false"), chats.calls.drop(1))
        assertTrue(model.state.value.closed)
    }

    @Test fun `one person makes a chat, and more need a name for the group`() = runTest {
        val model = NewChatViewModel(chats, people, accounts)
        model.create()
        model.toggle(user("ben"))
        model.create()
        assertEquals("c1", model.state.value.chatId)

        val group = NewChatViewModel(chats, people, accounts)
        group.toggle(user("ben"))
        group.toggle(user("cleo"))
        group.toggle(user("dan"))
        group.toggle(user("ben"))
        group.create()
        group.onTitle("Trip")
        group.create()
        assertEquals(listOf("start ben", "group Trip [cleo, dan]"), chats.calls)
    }

    @Test fun `a post that failed is sent again with the same id, and one that arrived isn't sent twice`() = runTest {
        val model = SendPostViewModel("p1", chats, people, accounts)
        chats.result = offline
        model.send(user("ben"))
        assertEquals(AppError.Offline, model.state.value.error)
        chats.result = ok
        model.send(user("ben"))
        model.send(user("ben"))
        assertEquals(Delivery.SENT, model.state.value.deliveries["ben"])
        assertEquals(2, chats.sentPosts.size)
        assertEquals(1, chats.sentPosts.toSet().size)
    }
}
