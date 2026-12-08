package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import okhttp3.RequestBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Url

@JsonClass(generateAdapter = true)
data class AttachmentDto(
    val id: String,
    val kind: String,
    /** Needs the session's token. Relative in live events. */
    val url: String,
    @Json(name = "original_name") val originalName: String,
    val width: Int?,
    val height: Int?,
    @Json(name = "processing_status") val processingStatus: String,
)

@JsonClass(generateAdapter = true)
data class SharedPostDto(
    val id: String,
    val kind: String,
    val author: UserDto,
    val caption: String,
    @Json(name = "thumbnail_url") val thumbnailUrl: String?,
)

@JsonClass(generateAdapter = true)
data class StoryPreviewDto(
    @Json(name = "is_available") val isAvailable: Boolean,
    @Json(name = "media_type") val mediaType: String?,
    @Json(name = "media_url") val mediaUrl: String?,
    val author: UserDto?,
)

@JsonClass(generateAdapter = true)
data class ReplyPreviewDto(
    val id: String,
    val sender: UserDto?,
    val kind: String,
    val body: String,
    @Json(name = "is_unsent") val isUnsent: Boolean,
)

@JsonClass(generateAdapter = true)
data class MessageReactionDto(@Json(name = "user_id") val userId: String, val emoji: String)

@JsonClass(generateAdapter = true)
data class MessageDto(
    val id: String,
    @Json(name = "conversation_id") val conversationId: String,
    @Json(name = "client_id") val clientId: String,
    /** `null` once their account is deleted. */
    val sender: UserDto?,
    val kind: String,
    val body: String,
    val attachment: AttachmentDto?,
    @Json(name = "shared_post") val sharedPost: SharedPostDto?,
    val story: StoryPreviewDto?,
    @Json(name = "reply_to") val replyTo: ReplyPreviewDto?,
    val reactions: List<MessageReactionDto>,
    @Json(name = "is_unsent") val isUnsent: Boolean,
    @Json(name = "created_at") val createdAt: String,
)

@JsonClass(generateAdapter = true)
data class MemberDto(
    val user: UserDto,
    val status: String,
    /** `null` when never, or when either side turned read receipts off. */
    @Json(name = "last_read_at") val lastReadAt: String?,
)

@JsonClass(generateAdapter = true)
data class ConversationDto(
    val id: String,
    val kind: String,
    val title: String,
    val members: List<MemberDto>,
    @Json(name = "my_status") val myStatus: String,
    @Json(name = "is_muted") val isMuted: Boolean,
    /** Only counted in lists; 0 for a single conversation. */
    @Json(name = "unread_count") val unreadCount: Int,
    @Json(name = "last_message") val lastMessage: MessageDto?,
    @Json(name = "last_message_at") val lastMessageAt: String?,
    @Json(name = "created_at") val createdAt: String,
)

@JsonClass(generateAdapter = true)
data class NewMessageDto(
    val body: String,
    /** Made by the app: sending again with the same one never makes a second message. */
    @Json(name = "client_id") val clientId: String,
    @Json(name = "attachment_id") val attachmentId: String? = null,
    @Json(name = "reply_to_id") val replyToId: String? = null,
    @Json(name = "shared_post_id") val sharedPostId: String? = null,
)

@JsonClass(generateAdapter = true)
data class NewChatDto(val username: String)

@JsonClass(generateAdapter = true)
data class NewGroupDto(val title: String, val usernames: List<String>)

interface ChatApi {
    @GET
    suspend fun conversations(@Url path: String): PageDto<ConversationDto>

    @GET("api/v1/conversations/{id}/")
    suspend fun conversation(@Path("id") id: String): ConversationDto

    /** Opens the one conversation the two people have, or starts it. */
    @POST("api/v1/conversations/direct/")
    suspend fun start(@Body body: NewChatDto): ConversationDto

    @POST("api/v1/conversations/group/")
    suspend fun createGroup(@Body body: NewGroupDto): ConversationDto

    /** Newest first. */
    @GET
    suspend fun messages(@Url path: String): PageDto<MessageDto>

    @POST("api/v1/conversations/{id}/messages/")
    suspend fun send(@Path("id") id: String, @Body body: NewMessageDto): MessageDto

    @POST("api/v1/messages/attachments/")
    suspend fun upload(@Body body: RequestBody): AttachmentDto

    @POST("api/v1/conversations/{id}/read/")
    suspend fun markRead(@Path("id") id: String)

    @POST("api/v1/conversations/{id}/accept/")
    suspend fun accept(@Path("id") id: String)

    @POST("api/v1/conversations/{id}/decline/")
    suspend fun decline(@Path("id") id: String)

    @POST("api/v1/conversations/{id}/leave/")
    suspend fun leave(@Path("id") id: String)

    @POST("api/v1/conversations/{id}/mute/")
    suspend fun mute(@Path("id") id: String)

    @DELETE("api/v1/conversations/{id}/mute/")
    suspend fun unmute(@Path("id") id: String)

    @POST("api/v1/messages/{id}/react/")
    suspend fun react(@Path("id") messageId: String, @Body body: ReactionDto)

    @DELETE("api/v1/messages/{id}/react/")
    suspend fun unreact(@Path("id") messageId: String)

    @POST("api/v1/messages/{id}/unsend/")
    suspend fun unsend(@Path("id") messageId: String)

    @POST("api/v1/messages/{id}/hide/")
    suspend fun hide(@Path("id") messageId: String)
}

fun photoAttachment(jpeg: ByteArray): RequestBody = form("file", jpeg).build()

fun videoAttachment(video: RequestBody): RequestBody = form("file", video).build()
