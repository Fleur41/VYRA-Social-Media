package com.vyra.core.data

import com.vyra.core.network.AttachmentDto
import com.vyra.core.network.ConversationDto
import com.vyra.core.network.MessageDto
import com.vyra.core.network.MessageReactionDto
import com.vyra.core.network.UserDto
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Live events have addresses without our server's name, so those are completed here. */
internal class ChatMapper(baseUrl: String) {
    private val base = baseUrl.toHttpUrl()

    private fun absolute(url: String?): String? = url?.let { base.resolve(it)?.toString() }

    private fun UserDto.mapped() = toUser().let { it.copy(avatarUrl = absolute(it.avatarUrl)) }

    private fun AttachmentDto.mapped() = ChatAttachment(
        kind = when (kind) {
            "image" -> AttachmentKind.PHOTO
            "video" -> AttachmentKind.VIDEO
            "voice" -> AttachmentKind.VOICE
            else -> AttachmentKind.FILE
        },
        url = absolute(url).orEmpty(),
        name = originalName,
        aspectRatio = aspectRatio(width, height),
        videoStatus = VideoStatus.of(processingStatus),
        id = id,
        mimeType = contentType,
        size = size,
        seconds = durationSeconds,
    )

    fun message(dto: MessageDto, me: String): ChatMessage {
        val isOwn = dto.sender?.id == me
        return ChatMessage(
            // Others choose their own client ids, so only yours can be trusted to be unique.
            key = if (isOwn && dto.clientId.isNotEmpty()) dto.clientId else dto.id,
            id = dto.id,
            chatId = dto.conversationId,
            sender = dto.sender?.mapped(),
            isOwn = isOwn,
            kind = kind(dto.kind),
            text = dto.body,
            attachment = dto.attachment?.mapped(),
            post = dto.sharedPost?.let { SharedPost(it.id, it.author.mapped(), it.caption, absolute(it.thumbnailUrl)) },
            story = dto.story?.let {
                AnsweredStory(it.isAvailable, it.author?.mapped(), absolute(it.mediaUrl).takeIf { _ -> it.mediaType == "image" })
            },
            quoted = dto.replyTo?.let {
                QuotedMessage(it.id, it.sender?.mapped(), kind(it.kind), it.body, it.isUnsent)
            },
            reactions = reactions(dto.reactions),
            myReaction = reactions(dto.reactions)[me],
            isUnsent = dto.isUnsent,
            createdAt = instant(dto.createdAt),
        )
    }

    fun chat(dto: ConversationDto, me: String) = Chat(
        id = dto.id,
        isGroup = dto.kind == "group",
        title = dto.title,
        others = dto.members.filter { it.user.id != me }
            .map { ChatMember(it.user.mapped(), it.lastReadAt?.let(::instant), isAdmin = it.role == "admin") },
        status = if (dto.myStatus == "request") ChatStatus.REQUEST else ChatStatus.ACTIVE,
        amAdmin = dto.myRole == "admin" && dto.myStatus == "active",
        isMuted = dto.isMuted,
        unread = dto.unreadCount,
        lastMessage = dto.lastMessage?.let { message(it, me) },
        lastActivity = instant(dto.lastMessageAt ?: dto.createdAt),
    )

    private fun kind(value: String) = when (value) {
        "attachment" -> MessageKind.ATTACHMENT
        "post_share" -> MessageKind.POST
        "story_reply" -> MessageKind.STORY_REPLY
        "system" -> MessageKind.SYSTEM
        else -> MessageKind.TEXT
    }
}

internal fun reactions(list: List<MessageReactionDto>) = list.associate { it.userId to it.emoji }
