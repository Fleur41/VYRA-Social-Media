package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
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

@JsonClass(generateAdapter = true)
data class HighlightDto(
    val id: String,
    val title: String,
    @Json(name = "cover_url") val coverUrl: String?,
    @Json(name = "cover_media_type") val coverMediaType: String?,
    @Json(name = "story_count") val storyCount: Int,
)

@JsonClass(generateAdapter = true)
data class HighlightDetailDto(
    val id: String,
    val title: String,
    @Json(name = "cover_url") val coverUrl: String?,
    /** In order; only those you may see. */
    val stories: List<StoryDto>,
)

@JsonClass(generateAdapter = true)
data class NewHighlightDto(
    val title: String,
    @Json(name = "story_ids") val storyIds: List<String>,
    @Json(name = "cover_story_id") val coverStoryId: String?,
)

/** Only what's given changes. */
@JsonClass(generateAdapter = true)
data class HighlightChangeDto(
    val title: String? = null,
    /** The whole new order. */
    @Json(name = "story_ids") val storyIds: List<String>? = null,
    @Json(name = "cover_story_id") val coverStoryId: String? = null,
)

@JsonClass(generateAdapter = true)
data class StoryIdsDto(@Json(name = "story_ids") val storyIds: List<String>)

/** The one setting stories need from `me/settings/`. */
@JsonClass(generateAdapter = true)
data class StoryArchiveSettingDto(@Json(name = "archive_stories") val archiveStories: Boolean? = null)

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

    /** In the order they're shown on the profile. */
    @GET("api/v1/users/{username}/highlights/")
    suspend fun highlights(@Path("username") username: String): List<HighlightDto>

    @GET("api/v1/highlights/{id}/")
    suspend fun highlight(@Path("id") id: String): HighlightDetailDto

    @POST("api/v1/highlights/")
    suspend fun createHighlight(@Body body: NewHighlightDto): HighlightDetailDto

    @PATCH("api/v1/highlights/{id}/")
    suspend fun changeHighlight(@Path("id") id: String, @Body body: HighlightChangeDto): HighlightDetailDto

    @DELETE("api/v1/highlights/{id}/")
    suspend fun deleteHighlight(@Path("id") id: String)

    /** At the end. */
    @POST("api/v1/highlights/{id}/stories/")
    suspend fun addToHighlight(@Path("id") id: String, @Body body: StoryIdsDto): HighlightDetailDto

    /** Past its day, in no other highlight and with no archive, the story is deleted for good. */
    @DELETE("api/v1/highlights/{id}/stories/{storyId}/")
    suspend fun removeFromHighlight(@Path("id") id: String, @Path("storyId") storyId: String)

    /** Your stories past their day that are kept: `Paths.STORY_ARCHIVE` or a page's [PageDto.nextPath]. */
    @GET
    suspend fun archive(@Url path: String): PageDto<StoryDto>

    @GET("api/v1/me/settings/")
    suspend fun archiveSetting(): StoryArchiveSettingDto

    @PATCH("api/v1/me/settings/")
    suspend fun setArchive(@Body body: StoryArchiveSettingDto): StoryArchiveSettingDto
}

fun storyUpload(jpeg: ByteArray, caption: String, altText: String, audience: String, clientId: String = ""): RequestBody =
    form("file", jpeg).withStory(caption, altText, audience, clientId)

fun storyUpload(video: RequestBody, caption: String, altText: String, audience: String, clientId: String = ""): RequestBody =
    form("file", video).withStory(caption, altText, audience, clientId)

private fun MultipartBody.Builder.withStory(caption: String, altText: String, audience: String, clientId: String) =
    addFormDataPart("caption", caption)
        .addFormDataPart("alt_text", altText)
        .addFormDataPart("audience", audience)
        // Sending the same one again never makes a second story.
        .addFormDataPart("client_id", clientId)
        .build()
