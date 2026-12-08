package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Url

@JsonClass(generateAdapter = true)
data class TrayEntryDto(val user: UserDto, @Json(name = "has_unseen") val hasUnseen: Boolean)

@JsonClass(generateAdapter = true)
data class StoryDto(
    val id: String,
    val author: UserDto,
    @Json(name = "media_url") val mediaUrl: String?,
    @Json(name = "media_type") val mediaType: String,
    val caption: String,
    @Json(name = "alt_text") val altText: String,
    val audience: String,
    @Json(name = "allow_reactions") val allowReactions: Boolean,
    @Json(name = "allow_replies") val allowReplies: Boolean,
    @Json(name = "processing_status") val processingStatus: String,
    @Json(name = "created_at") val createdAt: String,
    @Json(name = "viewer_has_seen") val viewerHasSeen: Boolean,
    @Json(name = "viewer_reaction") val viewerReaction: String?,
    @Json(name = "is_own") val isOwn: Boolean,
    /** `null` on other people's stories. */
    @Json(name = "view_count") val viewCount: Int?,
)

@JsonClass(generateAdapter = true)
data class StoryViewerDto(val user: UserDto, val reaction: String?)

@JsonClass(generateAdapter = true)
data class ReactionDto(val emoji: String)

@JsonClass(generateAdapter = true)
data class StoryReplyDto(val body: String, @Json(name = "client_id") val clientId: String)

interface StoryApi {
    @GET("api/v1/stories/tray/")
    suspend fun tray(): List<TrayEntryDto>

    /** Someone's stories: `Paths.stories` or a page's [PageDto.nextPath]. */
    @GET
    suspend fun stories(@Url path: String): PageDto<StoryDto>

    @POST("api/v1/stories/")
    suspend fun create(@Body body: RequestBody): StoryDto

    @DELETE("api/v1/stories/{id}/")
    suspend fun delete(@Path("id") id: String)

    @POST("api/v1/stories/{id}/view/")
    suspend fun markViewed(@Path("id") id: String)

    @POST("api/v1/stories/{id}/react/")
    suspend fun react(@Path("id") id: String, @Body body: ReactionDto): ReactionDto

    @DELETE("api/v1/stories/{id}/react/")
    suspend fun unreact(@Path("id") id: String)

    /** Arrives as a message in the chat with the author. */
    @POST("api/v1/stories/{id}/reply/")
    suspend fun reply(@Path("id") id: String, @Body body: StoryReplyDto): MessageDto

    @GET
    suspend fun viewers(@Url path: String): PageDto<StoryViewerDto>
}

fun storyUpload(jpeg: ByteArray, caption: String, altText: String, audience: String): RequestBody =
    form("file", jpeg).withStory(caption, altText, audience)

fun storyUpload(video: RequestBody, caption: String, altText: String, audience: String): RequestBody =
    form("file", video).withStory(caption, altText, audience)

private fun MultipartBody.Builder.withStory(caption: String, altText: String, audience: String) =
    addFormDataPart("caption", caption)
        .addFormDataPart("alt_text", altText)
        .addFormDataPart("audience", audience)
        .build()
