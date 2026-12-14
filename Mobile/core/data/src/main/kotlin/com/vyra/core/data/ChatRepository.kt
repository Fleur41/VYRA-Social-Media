package com.vyra.core.data

import com.vyra.core.common.AppConfig
import com.vyra.core.common.AppScope
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.database.AccountDao
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.ChatApi
import com.vyra.core.network.ChatEvent
import com.vyra.core.network.ChatSocket
import com.vyra.core.network.ConnectionLost
import com.vyra.core.network.ConversationDto
import com.vyra.core.network.GroupNameDto
import com.vyra.core.network.MessageDto
import com.vyra.core.network.NetworkMonitor
import com.vyra.core.network.NewChatDto
import com.vyra.core.network.NewMembersDto
import com.vyra.core.network.NewGroupDto
import com.vyra.core.network.NewMessageDto
import com.vyra.core.network.Paths
import com.vyra.core.network.ReactionDto
import com.vyra.core.network.fileAttachment
import com.vyra.core.network.photoAttachment
import com.vyra.core.network.videoAttachment
import com.vyra.core.network.voiceAttachment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Something on this phone to send: a photo or video, a document, or a voice recording. */
data class ChatFile(
    val uri: String,
    val kind: AttachmentKind,
    /** What a document is called. */
    val name: String = "",
    /** How long a voice recording is. */
    val seconds: Double? = null,
) {
    val isVideo get() = kind == AttachmentKind.VIDEO
}

/**
 * Messages are private, so they stay in memory and never go to the phone's storage. While the app is
 * open the server sends what's new; after every (re)connection the lists are loaded again, because
 * events from before it are gone.
 */
interface ChatRepository {
    /** Chats with something new, without the muted ones. */
    val unread: Flow<Int>

    /** Goes up with every connection: what's on screen may have missed something. */
    val connections: StateFlow<Int>

    /** Runs until cancelled, for as long as the app is visible. */
    suspend fun stayConnected()

    fun chats(box: ChatBox): Flow<ChatList>
    suspend fun refresh(box: ChatBox): Outcome<Unit>
    suspend fun loadMore(box: ChatBox): Outcome<Unit>

    fun thread(chatId: String): Flow<ChatThread>

    /** Loads the chat and its newest messages. */
    suspend fun open(chatId: String): Outcome<Unit>
    suspend fun loadOlder(chatId: String): Outcome<Unit>

    /** The chat with someone. They only hear of it once there's a message. */
    suspend fun start(username: String): Outcome<String>
    suspend fun createGroup(title: String, usernames: List<String>): Outcome<String>

    /** These three are for group admins; everyone in the group sees a note about it. */
    suspend fun rename(chatId: String, title: String): Outcome<Unit>
    suspend fun addPeople(chatId: String, usernames: List<String>): Outcome<Unit>
    suspend fun removePerson(chatId: String, username: String): Outcome<Unit>

    /** Shows the message at once, and sends it even when the person leaves the screen. */
    fun send(chatId: String, text: String, quoted: ChatMessage? = null, file: ChatFile? = null)
    fun retry(message: ChatMessage)
    fun discard(message: ChatMessage)

    /** Sending again with the same [clientId] never makes a second message. */
    suspend fun sendPost(chatId: String, postId: String, clientId: String): Outcome<Unit>

    fun setTyping(chatId: String, isTyping: Boolean)
    suspend fun markRead(chatId: String): Outcome<Unit>

    /** `null` takes the reaction back. */
    suspend fun react(message: ChatMessage, emoji: String?): Outcome<Unit>

    /** For everyone. The server allows it for 15 minutes. */
    suspend fun unsend(message: ChatMessage): Outcome<Unit>

    /** Only for you. */
    suspend fun hide(message: ChatMessage): Outcome<Unit>
    suspend fun setMuted(chatId: String, muted: Boolean): Outcome<Unit>

    /** A declined request disappears; the sender isn't told. */
    suspend fun answerRequest(chatId: String, accept: Boolean): Outcome<Unit>

    /** Leaves a group, or deletes a chat of two for you only. */
    suspend fun leave(chatId: String): Outcome<Unit>

    /** Forgets everything when someone signs out. */
    fun clear()

    companion object {
        /** What the server accepts. */
        val REACTIONS = listOf("❤️", "😂", "😮", "😢", "🔥", "👍", "🙏", "😍")
        const val MAX_VIDEO_SECONDS = 600
        const val MAX_VOICE_SECONDS = 300
        const val MAX_GROUP = 64
        const val MAX_TEXT = 4000
        const val MAX_TITLE = 80
        val UNSEND_WINDOW: Duration = Duration.ofMinutes(15)
    }
}

@Singleton
internal class DefaultChatRepository @Inject constructor(
    private val api: ChatApi,
    private val socket: ChatSocket,
    private val caller: ApiCaller,
    private val accounts: AccountDao,
    private val photos: PhotoEncoder,
    private val videos: VideoReader,
    private val documents: DocumentReader,
    private val tray: NotificationTray,
    config: AppConfig,
    @AppScope appScope: CoroutineScope,
    private val network: NetworkMonitor,
) : ChatRepository {
    private val mapper = ChatMapper(config.baseUrl)
    private val store = MutableStateFlow(ChatStore())

    // Its work ends on signing out, but not with a screen.
    private val scope = CoroutineScope(appScope.coroutineContext + SupervisorJob(appScope.coroutineContext.job))
    private val outgoing = ConcurrentHashMap<String, Outgoing>()
    private val sendLocks = ConcurrentHashMap<String, Mutex>()
    private val loadingMore = ConcurrentHashMap.newKeySet<String>()

    // Goes up on signing out, so an answer still on its way can't show the last person's messages.
    @Volatile private var session = 0

    private val _connections = MutableStateFlow(0)
    override val connections: StateFlow<Int> = _connections.asStateFlow()

    override val unread = store.map { s -> s.inbox.chats.count { it.unread > 0 && !it.isMuted } }.distinctUntilChanged()

    override suspend fun stayConnected() {
        var wait = FIRST_WAIT
        while (true) {
            var refused = false
            try {
                socket.events().collect { event ->
                    if (event == ChatEvent.Connected) {
                        wait = FIRST_WAIT
                        _connections.update { it + 1 }
                        scope.launch { refreshAll() }
                    }
                    handle(event)
                }
            } catch (e: ConnectionLost) {
                refused = e.refused
            }
            // Back online, it tries again at once instead of waiting.
            val cameBack = withTimeoutOrNull(wait) { network.online.dropWhile { it }.first { it } } != null
            wait = if (cameBack) FIRST_WAIT else (wait * 2).coerceAtMost(LONGEST_WAIT)
            // Any call gets a new token if the old one has expired.
            if (refused) refresh(ChatBox.INBOX)
        }
    }

    private suspend fun handle(event: ChatEvent) {
        when (event) {
            ChatEvent.Connected -> Unit
            is ChatEvent.NewMessage -> received(event.message)
            is ChatEvent.Updated -> {
                val message = mapper.message(event.message, me())
                store.update { it.changeMessage(message.chatId, message.id) { message } }
            }
            is ChatEvent.Unsent -> {
                store.update { it.changeMessage(event.conversationId, event.messageId, ChatMessage::emptied) }
                // It may have been counted as unread.
                scope.launch { refresh(ChatBox.INBOX) }
            }
            is ChatEvent.Reactions -> {
                val me = me()
                val reactions = reactions(event.reactions)
                store.update { s ->
                    s.changeMessage(event.conversationId, event.messageId) {
                        it.copy(reactions = reactions, myReaction = reactions[me])
                    }
                }
            }
            is ChatEvent.Read -> {
                val time = instant(event.lastReadAt)
                store.update { s ->
                    s.changeChat(event.conversationId) { chat ->
                        chat.copy(others = chat.others.map { if (it.user.id == event.userId) it.copy(lastRead = time) else it })
                    }
                }
            }
            is ChatEvent.Typing -> typing(event)
        }
    }

    private fun typing(event: ChatEvent.Typing) {
        val stamp = Any()
        store.update { s ->
            s.changeThread(event.conversationId) {
                it.copy(typing = if (event.isTyping) it.typing + (event.userId to stamp) else it.typing - event.userId)
            }
        }
        if (!event.isTyping) return
        // In case "stopped typing" never arrives.
        scope.launch {
            delay(TYPING_ENDS)
            store.update { s ->
                s.changeThread(event.conversationId) {
                    if (it.typing[event.userId] === stamp) it.copy(typing = it.typing - event.userId) else it
                }
            }
        }
    }

    /** A message from the server, perhaps not for the first time: as an answer and as an event. */
    private suspend fun received(dto: MessageDto) {
        val asked = session
        val message = mapper.message(dto, me())
        if (asked != session) return
        val isKnown = store.value.run { (inbox.chats + requests.chats).any { it.id == message.chatId } }
        store.update { it.add(message) }
        if (message.isOwn) outgoing.remove(message.key)
        when {
            // Someone joined, left or changed the name.
            message.kind == MessageKind.SYSTEM -> scope.launch {
                refreshAll()
                if (message.chatId in store.value.threads) refreshChat(message.chatId)
            }
            !isKnown -> scope.launch { refreshAll() }
        }
    }

    override fun chats(box: ChatBox) = store.map { it.list(box) }.distinctUntilChanged()

    private suspend fun refreshAll() {
        refresh(ChatBox.INBOX)
        refresh(ChatBox.REQUESTS)
    }

    override suspend fun refresh(box: ChatBox) =
        loadChats(box, if (box == ChatBox.INBOX) Paths.CHATS else Paths.CHAT_REQUESTS, first = true)

    override suspend fun loadMore(box: ChatBox): Outcome<Unit> {
        val next = store.value.list(box).next ?: return Outcome.Success(Unit)
        return once(box.name) { loadChats(box, next, first = false) }
    }

    private suspend fun loadChats(box: ChatBox, path: String, first: Boolean): Outcome<Unit> {
        val asked = session
        return caller.call { api.conversations(path) }.map { page ->
            val me = me()
            val chats = page.results.map { mapper.chat(it, me) }
            if (asked == session) {
                store.update { s ->
                    val old = s.list(box)
                    val known = chats.mapTo(mutableSetOf()) { it.id }
                    val kept = old.chats.filter { it.id !in known }
                    val list = when {
                        !first -> ChatList(kept + chats, true, page.nextPath)
                        // What was loaded by scrolling down stays, if it continues this page.
                        page.next != null && kept.size < old.chats.size -> {
                            val older = kept.filter { it.lastActivity < chats.last().lastActivity }
                            ChatList(chats + older, true, if (older.isEmpty()) page.nextPath else old.next)
                        }
                        else -> ChatList(chats, true, page.nextPath)
                    }
                    chats.fold(s.with(box, list)) { store, chat -> store.changeThread(chat.id) { it.copy(chat = chat) } }
                }
            }
        }
    }

    override fun thread(chatId: String) =
        store.map { it.threads[chatId]?.view() ?: ChatThread() }.distinctUntilChanged()

    override suspend fun open(chatId: String): Outcome<Unit> = coroutineScope {
        val asked = session
        tray.clearChat(chatId)
        store.update { s -> if (chatId in s.threads) s else s.copy(threads = s.threads + (chatId to Thread(s.chat(chatId)))) }
        val chat = async { refreshChat(chatId) }
        val before = store.value.threads[chatId]?.messages.orEmpty().mapTo(mutableSetOf()) { it.id }
        val page = caller.call { api.messages(Paths.messages(chatId)) }
        val details = chat.await()
        when {
            page is Outcome.Failure -> page
            details is Outcome.Failure -> details
            else -> page.map { found ->
                val me = me()
                val messages = found.results.map { mapper.message(it, me) }
                if (asked == session) {
                    store.update { s -> s.changeThread(chatId) { it.merge(messages, found.nextPath, before) } }
                }
            }
        }.also { result ->
            // Left or removed meanwhile: what's on the phone must go too.
            if (result is Outcome.Failure && result.error.isRefusal && asked == session) forget(chatId)
        }
    }

    private suspend fun refreshChat(chatId: String): Outcome<Unit> {
        val asked = session
        return caller.call { api.conversation(chatId) }.map { dto ->
            val chat = mapper.chat(dto, me())
            if (asked == session) {
                store.update { s ->
                    // Only lists count what's unread.
                    s.changeThread(chatId) { it.copy(chat = it.chat ?: chat) }
                        .changeChat(chatId) { chat.copy(unread = it.unread) }
                }
            }
        }
    }

    override suspend fun loadOlder(chatId: String): Outcome<Unit> {
        val asked = session
        val next = store.value.threads[chatId]?.next ?: return Outcome.Success(Unit)
        return once(chatId) {
            caller.call { api.messages(next) }.map { page ->
                val me = me()
                val older = page.results.map { mapper.message(it, me) }
                if (asked == session) {
                    store.update { s ->
                        s.changeThread(chatId) { thread ->
                            val known = thread.messages.mapTo(mutableSetOf()) { it.id }
                            thread.copy(messages = thread.messages + older.filter { it.id !in known }, next = page.nextPath)
                        }
                    }
                }
            }
        }
    }

    /** Scrolling asks for the same page many times. */
    private suspend fun once(what: String, load: suspend () -> Outcome<Unit>): Outcome<Unit> {
        if (!loadingMore.add(what)) return Outcome.Success(Unit)
        return try {
            load()
        } finally {
            loadingMore.remove(what)
        }
    }

    override suspend fun start(username: String) = newChat { api.start(NewChatDto(username)) }

    override suspend fun createGroup(title: String, usernames: List<String>) =
        newChat { api.createGroup(NewGroupDto(title.trim(), usernames)) }
            .also { if (it is Outcome.Success) refresh(ChatBox.INBOX) }

    override suspend fun rename(chatId: String, title: String) =
        changeGroup(chatId) { api.rename(chatId, GroupNameDto(title.trim())) }

    override suspend fun addPeople(chatId: String, usernames: List<String>) =
        changeGroup(chatId) { api.addMembers(chatId, NewMembersDto(usernames)) }

    override suspend fun removePerson(chatId: String, username: String): Outcome<Unit> =
        when (val removed = caller.call { api.removeMember(chatId, username) }) {
            is Outcome.Success -> refreshChat(chatId)
            is Outcome.Failure -> removed
        }

    /** Shows the group as the server now has it. */
    private suspend fun changeGroup(chatId: String, request: suspend () -> ConversationDto): Outcome<Unit> {
        val asked = session
        return caller.call(request).map { dto ->
            val chat = mapper.chat(dto, me())
            if (asked == session) {
                store.update { s ->
                    s.changeThread(chatId) { it.copy(chat = it.chat ?: chat) }
                        .changeChat(chatId) { chat.copy(unread = it.unread, lastMessage = it.lastMessage, lastActivity = it.lastActivity) }
                }
            }
        }
    }

    private suspend fun newChat(request: suspend () -> ConversationDto): Outcome<String> {
        val asked = session
        return caller.call(request).map { dto ->
            val chat = mapper.chat(dto, me())
            if (asked == session) {
                store.update { s -> if (chat.id in s.threads) s else s.copy(threads = s.threads + (chat.id to Thread(chat))) }
            }
            chat.id
        }
    }

    override fun send(chatId: String, text: String, quoted: ChatMessage?, file: ChatFile?) {
        val body = text.trim()
        if (body.isEmpty() && file == null) return
        val key = UUID.randomUUID().toString()
        val message = ChatMessage(
            key = key,
            id = null,
            chatId = chatId,
            sender = null,
            isOwn = true,
            kind = if (file == null) MessageKind.TEXT else MessageKind.ATTACHMENT,
            text = body,
            attachment = file?.let {
                ChatAttachment(
                    kind = it.kind,
                    url = it.uri,
                    name = it.name,
                    aspectRatio = 1f,
                    videoStatus = VideoStatus.READY,
                    seconds = it.seconds,
                )
            },
            post = null,
            story = null,
            quoted = quoted?.id?.let { QuotedMessage(it, quoted.sender, quoted.kind, quoted.text, quoted.isUnsent) },
            reactions = emptyMap(),
            myReaction = null,
            isUnsent = false,
            createdAt = Instant.now(),
        )
        store.update { s -> s.changeThread(chatId) { it.copy(pending = it.pending + message) } }
        outgoing[key] = Outgoing(chatId, key, body, quoted?.id, file)
        deliver(outgoing.getValue(key))
    }

    override fun retry(message: ChatMessage) {
        val waiting = outgoing[message.key] ?: return
        changePending(message.chatId, message.key) { it.copy(failure = null) }
        deliver(waiting)
    }

    override fun discard(message: ChatMessage) {
        outgoing.remove(message.key)?.file?.let { documents.forget(it.uri) }
        store.update { s ->
            s.changeThread(message.chatId) { it.copy(pending = it.pending.filter { p -> p.key != message.key }) }
        }
    }

    /** Starts at once, so that messages wait for each other in the order they were written. */
    private fun deliver(message: Outgoing) = scope.launch(start = CoroutineStart.UNDISPATCHED) {
        val failure = upload(message) ?: sendLocks.getOrPut(message.chatId, ::Mutex).withLock {
            val body = NewMessageDto(message.text, message.key, message.attachmentId, message.quotedId)
            when (val result = caller.call { api.send(message.chatId, body) }) {
                is Outcome.Success -> {
                    received(result.data)
                    null
                }
                is Outcome.Failure -> SendFailure.Refused(result.error)
            }
        }
        if (failure != null) changePending(message.chatId, message.key) { it.copy(failure = failure, uploaded = null) }
    }

    /** `null` when there's nothing (left) to upload. */
    private suspend fun upload(message: Outgoing): SendFailure? {
        val file = message.file ?: return null
        if (message.attachmentId != null) return null
        val body = when (file.kind) {
            AttachmentKind.VOICE, AttachmentKind.FILE -> {
                val isVoice = file.kind == AttachmentKind.VOICE
                val document = documents.read(file.uri, VOICE_TYPE.takeIf { isVoice })
                    ?: return SendFailure.BadFile(FileProblem.UNREADABLE)
                document.problem(isVoice)?.let { return SendFailure.BadFile(it) }
                if (isVoice) voiceAttachment(document.body(), file.seconds ?: 0.0) else fileAttachment(document.name, document.body())
            }
            AttachmentKind.VIDEO -> {
                val video = videos.read(file.uri) ?: return SendFailure.BadVideo(VideoProblem.UNREADABLE)
                video.problem(ChatRepository.MAX_VIDEO_SECONDS)?.let { return SendFailure.BadVideo(it) }
                var shown = -1
                videoAttachment(
                    video.body { sent ->
                        val percent = (sent * 100).toInt()
                        if (percent != shown) {
                            shown = percent
                            changePending(message.chatId, message.key) { it.copy(uploaded = sent) }
                        }
                    },
                )
            }
            AttachmentKind.PHOTO -> photoAttachment(photos.encode(file.uri) ?: return SendFailure.UnreadablePhoto)
        }
        return when (val result = caller.call { api.upload(body) }) {
            is Outcome.Success -> {
                message.attachmentId = result.data.id
                // The server has it now.
                documents.forget(file.uri)
                null
            }
            is Outcome.Failure -> SendFailure.Refused(result.error)
        }
    }

    private fun changePending(chatId: String, key: String, change: (ChatMessage) -> ChatMessage) = store.update { s ->
        s.changeThread(chatId) { it.copy(pending = it.pending.map { p -> if (p.key == key) change(p) else p }) }
    }

    override suspend fun sendPost(chatId: String, postId: String, clientId: String) =
        when (val result = caller.call { api.send(chatId, NewMessageDto("", clientId, sharedPostId = postId)) }) {
            is Outcome.Success -> Outcome.Success(received(result.data))
            is Outcome.Failure -> result
        }

    override fun setTyping(chatId: String, isTyping: Boolean) = socket.sendTyping(chatId, isTyping)

    override suspend fun markRead(chatId: String): Outcome<Unit> {
        store.update { s -> s.changeChat(chatId) { it.copy(unread = 0) } }
        return caller.call { api.markRead(chatId) }
    }

    override suspend fun react(message: ChatMessage, emoji: String?): Outcome<Unit> {
        val id = message.id ?: return Outcome.Success(Unit)
        val me = me()
        fun show(reaction: String?) = store.update { s ->
            s.changeMessage(message.chatId, id) {
                val others = it.reactions - me
                it.copy(reactions = if (reaction == null) others else others + (me to reaction), myReaction = reaction)
            }
        }
        show(emoji)
        return caller.call { if (emoji == null) api.unreact(id) else api.react(id, ReactionDto(emoji)) }
            .also { if (it is Outcome.Failure) show(message.myReaction) }
    }

    override suspend fun unsend(message: ChatMessage): Outcome<Unit> {
        val id = message.id ?: return Outcome.Success(Unit)
        return caller.call { api.unsend(id) }.map {
            store.update { it.changeMessage(message.chatId, id, ChatMessage::emptied) }
        }
    }

    override suspend fun hide(message: ChatMessage): Outcome<Unit> {
        val id = message.id ?: return Outcome.Success(Unit)
        return caller.call { api.hide(id) }.map {
            store.update { s ->
                s.changeThread(message.chatId) { it.copy(messages = it.messages.filter { m -> m.id != id }) }
            }
            // The list may have shown it as the last message.
            scope.launch { refresh(ChatBox.INBOX) }
        }
    }

    override suspend fun setMuted(chatId: String, muted: Boolean) =
        caller.call { if (muted) api.mute(chatId) else api.unmute(chatId) }.map {
            store.update { s -> s.changeChat(chatId) { it.copy(isMuted = muted) } }
        }

    override suspend fun answerRequest(chatId: String, accept: Boolean) =
        caller.call { if (accept) api.accept(chatId) else api.decline(chatId) }.map {
            if (accept) store.update { s -> s.changeChat(chatId) { it.copy(status = ChatStatus.ACTIVE) } } else forget(chatId)
            refreshAll()
        }

    override suspend fun leave(chatId: String) = caller.call { api.leave(chatId) }.map { forget(chatId) }

    private fun forget(chatId: String) = store.update { s ->
        s.copy(
            inbox = s.inbox.copy(chats = s.inbox.chats.filter { it.id != chatId }),
            requests = s.requests.copy(chats = s.requests.chats.filter { it.id != chatId }),
            threads = s.threads - chatId,
        )
    }

    override fun clear() {
        session++
        scope.coroutineContext.job.cancelChildren()
        outgoing.clear()
        store.value = ChatStore()
    }

    private suspend fun me(): String = accounts.observe().first()?.id.orEmpty()

    private class Outgoing(val chatId: String, val key: String, val text: String, val quotedId: String?, val file: ChatFile?) {
        /** Kept for the next try, so nothing uploads twice. */
        @Volatile var attachmentId: String? = null
    }

    private companion object {
        const val FIRST_WAIT = 1_000L
        const val LONGEST_WAIT = 30_000L
        const val TYPING_ENDS = 6_000L
        const val VOICE_TYPE = "audio/mp4"
    }
}
