package com.vyra.core.data

import com.vyra.core.common.AppError
import java.time.Instant

data class ChatMember(
    val user: User,
    /** `null` if never, or when one of you turned read receipts off. */
    val lastRead: Instant?,
    /** Can rename a group and add or remove people. */
    val isAdmin: Boolean = false,
)

enum class ChatStatus {
    ACTIVE,

    /** Someone you don't follow wrote to you. They don't see that you read it until you accept. */
    REQUEST,
}

data class Chat(
    val id: String,
    val isGroup: Boolean,
    val title: String,
    /** Without you. */
    val others: List<ChatMember>,
    val status: ChatStatus,
    val isMuted: Boolean,
    val unread: Int,
    val lastMessage: ChatMessage?,
    val lastActivity: Instant,
    /** You can rename the group and add or remove people. */
    val amAdmin: Boolean = false,
) {
    /** The other person in a chat of two, unless their account is gone. */
    val person get() = if (isGroup) null else others.firstOrNull()?.user
}

enum class AttachmentKind { PHOTO, VIDEO, VOICE, FILE }

data class ChatAttachment(
    val kind: AttachmentKind,
    /** From the server, or on this phone while it's being sent. */
    val url: String,
    val name: String,
    val aspectRatio: Float,
    val videoStatus: VideoStatus,
    /** The server's id; empty while it's being sent. */
    val id: String = "",
    val mimeType: String = "",
    /** In bytes; 0 if unknown. */
    val size: Long = 0,
    /** How long a voice note is. */
    val seconds: Double? = null,
)

data class SharedPost(val id: String, val author: User, val caption: String, val imageUrl: String?)

/** Which story a message answers. [imageUrl] is only there for photos. */
data class AnsweredStory(val isAvailable: Boolean, val author: User?, val imageUrl: String?)

data class QuotedMessage(val id: String, val sender: User?, val kind: MessageKind, val text: String, val isUnsent: Boolean)

enum class MessageKind {
    TEXT,
    ATTACHMENT,
    POST,
    STORY_REPLY,

    /** From VYRA, such as "@amina left". */
    SYSTEM,
}

data class ChatMessage(
    /** The same before and after sending, so the message keeps its place on screen. */
    val key: String,
    /** `null` until the server has it. */
    val id: String?,
    val chatId: String,
    /** `null` once their account is deleted. */
    val sender: User?,
    val isOwn: Boolean,
    val kind: MessageKind,
    val text: String,
    val attachment: ChatAttachment?,
    /** `null` too when you can't see the post (any more). */
    val post: SharedPost?,
    val story: AnsweredStory?,
    val quoted: QuotedMessage?,
    /** Emoji by the id of who reacted. */
    val reactions: Map<String, String>,
    val myReaction: String?,
    val isUnsent: Boolean,
    val createdAt: Instant,
    /** Why it wasn't sent. It can be tried again. */
    val failure: SendFailure? = null,
    /** From 0 to 1 while a video uploads. */
    val uploaded: Float? = null,
) {
    val isSent get() = id != null
}

sealed interface SendFailure {
    data class Refused(val error: AppError) : SendFailure
    data object UnreadablePhoto : SendFailure
    data class BadVideo(val problem: VideoProblem) : SendFailure
    data class BadFile(val problem: FileProblem) : SendFailure
}

/** Chats, newest first. */
data class ChatList(
    val chats: List<Chat> = emptyList(),
    val isLoaded: Boolean = false,
    internal val next: String? = null,
) {
    val hasMore get() = next != null
}

data class ChatThread(
    val chat: Chat? = null,
    /** Newest first, with those still on their way at the start. */
    val messages: List<ChatMessage> = emptyList(),
    val isLoaded: Boolean = false,
    val hasMore: Boolean = false,
    /** Who is typing right now. */
    val typing: List<User> = emptyList(),
)

enum class ChatBox { INBOX, REQUESTS }
