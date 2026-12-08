package com.vyra.core.data

/** Everything about chats that's in memory. Every change makes a new one. */
internal data class ChatStore(
    val inbox: ChatList = ChatList(),
    val requests: ChatList = ChatList(),
    /** The chats opened since the app started. */
    val threads: Map<String, Thread> = emptyMap(),
) {
    fun list(box: ChatBox) = if (box == ChatBox.INBOX) inbox else requests

    fun with(box: ChatBox, list: ChatList) = if (box == ChatBox.INBOX) copy(inbox = list) else copy(requests = list)

    fun chat(id: String) = (inbox.chats + requests.chats).firstOrNull { it.id == id }

    fun changeThread(id: String, change: (Thread) -> Thread): ChatStore {
        val thread = threads[id] ?: return this
        return copy(threads = threads + (id to change(thread)))
    }

    fun changeChat(id: String, change: (Chat) -> Chat): ChatStore {
        fun ChatList.changed() = copy(chats = chats.map { if (it.id == id) change(it) else it })
        return copy(inbox = inbox.changed(), requests = requests.changed())
            .changeThread(id) { it.copy(chat = it.chat?.let(change)) }
    }

    fun changeMessage(chatId: String, id: String?, change: (ChatMessage) -> ChatMessage): ChatStore =
        changeThread(chatId) { it.copy(messages = it.messages.map { m -> if (m.id == id) change(m) else m }) }
            .changeChat(chatId) { chat ->
                chat.copy(lastMessage = chat.lastMessage?.let { if (it.id == id) change(it) else it })
            }

    fun add(message: ChatMessage): ChatStore {
        val changed = changeThread(message.chatId) { it.add(message) }.changeChat(message.chatId) { chat ->
            val last = chat.lastMessage
            when {
                last?.id == message.id -> chat.copy(lastMessage = message)
                last != null && last.createdAt > message.createdAt -> chat
                else -> chat.copy(
                    lastMessage = message,
                    lastActivity = message.createdAt,
                    unread = if (message.isOwn) 0 else chat.unread + 1,
                )
            }
        }
        fun ChatList.sorted() = copy(chats = chats.sortedByDescending { it.lastActivity })
        return changed.copy(inbox = changed.inbox.sorted(), requests = changed.requests.sorted())
    }
}

internal data class Thread(
    val chat: Chat?,
    /** Not on the server yet, oldest first. */
    val pending: List<ChatMessage> = emptyList(),
    /** Newest first. */
    val messages: List<ChatMessage> = emptyList(),
    val next: String? = null,
    val isLoaded: Boolean = false,
    /** Who is typing, with something unique for each time they were. */
    val typing: Map<String, Any> = emptyMap(),
) {
    fun add(message: ChatMessage) = copy(
        pending = if (message.isOwn) pending.filter { it.key != message.key } else pending,
        messages = if (messages.any { it.id == message.id }) {
            messages.map { if (it.id == message.id) message else it }
        } else {
            (messages + message).sortedByDescending { it.createdAt }
        },
        typing = typing - message.sender?.id.orEmpty(),
    )

    /**
     * The newest [page], asked for when [before] were here. Messages that arrived since then stay, and
     * so do older ones if they continue the page. Others were deleted, or there's a gap before them.
     */
    fun merge(page: List<ChatMessage>, pageNext: String?, before: Set<String?>): Thread {
        val ids = page.mapTo(mutableSetOf()) { it.id }
        val continues = messages.any { it.id in ids }
        val older = if (continues) messages.filter { it.id !in ids && it.createdAt < page.last().createdAt } else emptyList()
        val arrived = messages.filter { it.id !in ids && it.id !in before }
        val keys = page.mapTo(mutableSetOf()) { it.key }
        return copy(
            pending = pending.filter { it.key !in keys },
            messages = (arrived + page + older).distinctBy { it.id }.sortedByDescending { it.createdAt },
            next = if (older.isEmpty()) pageNext else next,
            isLoaded = true,
        )
    }

    fun view() = ChatThread(
        chat = chat,
        messages = pending.asReversed() + messages,
        isLoaded = isLoaded,
        hasMore = next != null,
        typing = chat?.others.orEmpty().map { it.user }.filter { it.id in typing },
    )
}

/** What's left after taking a message back. */
internal fun ChatMessage.emptied() = copy(
    isUnsent = true,
    text = "",
    attachment = null,
    post = null,
    story = null,
    reactions = emptyMap(),
    myReaction = null,
)
