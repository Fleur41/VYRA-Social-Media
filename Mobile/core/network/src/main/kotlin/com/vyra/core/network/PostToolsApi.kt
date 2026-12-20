package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

/** What a post offers beyond liking and saving: downloads, translation, similar posts, sharing and, for its author, insights. */
interface PostToolsApi {
    /** Each action the sheet may show, and whether the server would allow it. */
    @GET("api/v1/posts/{id}/actions/")
    suspend fun actions(@Path("id") id: String): List<PostActionDto>

    /** Short-lived links that need no sign-in, so the phone's download manager can fetch them. */
    @POST("api/v1/posts/{id}/download/")
    suspend fun download(@Path("id") id: String): DownloadDto

    @POST("api/v1/posts/{id}/download-audio/")
    suspend fun downloadAudio(@Path("id") id: String): DownloadDto

    /** Counts a share outside VYRA and gives the link to send. */
    @POST("api/v1/posts/{id}/share/")
    suspend fun share(@Path("id") id: String, @Body body: ShareDto): ShareLinkDto

    @POST("api/v1/translate/")
    suspend fun translate(@Body body: TranslateDto): TranslationDto

    @GET("api/v1/posts/{id}/similar/")
    suspend fun similar(@Path("id") id: String): SimilarDto

    /** Only for the post's author. */
    @GET("api/v1/posts/{id}/insights/")
    suspend fun insights(@Path("id") id: String): InsightsDto
}

@JsonClass(generateAdapter = true)
data class PostActionDto(
    val action: String,
    val enabled: Boolean,
    val reason: String? = null,
)

@JsonClass(generateAdapter = true)
data class DownloadDto(
    val items: List<DownloadItemDto>,
    @Json(name = "expires_in") val expiresIn: Int? = null,
    val attribution: String = "",
)

@JsonClass(generateAdapter = true)
data class DownloadItemDto(
    val url: String,
    val filename: String,
    @Json(name = "media_type") val mediaType: String,
)

@JsonClass(generateAdapter = true)
data class ShareDto(val channel: String)

@JsonClass(generateAdapter = true)
data class ShareLinkDto(@Json(name = "share_url") val shareUrl: String)

@JsonClass(generateAdapter = true)
data class TranslateDto(
    @Json(name = "target_type") val targetType: String,
    @Json(name = "target_id") val targetId: String,
    /** Left out, the server uses the person's chosen translation language. */
    @Json(name = "target_language") val targetLanguage: String? = null,
)

@JsonClass(generateAdapter = true)
data class TranslationDto(
    val id: String,
    @Json(name = "translated_text") val translatedText: String,
    @Json(name = "source_language") val sourceLanguage: String? = null,
    @Json(name = "target_language") val targetLanguage: String? = null,
)

@JsonClass(generateAdapter = true)
data class SimilarDto(
    val results: List<SimilarResultDto>,
    @Json(name = "related_hashtags") val relatedHashtags: List<String> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class SimilarResultDto(
    val similarity: Double,
    val post: PostDto,
)

/** The "recent" numbers cover the last [recentDays] days; the others never expire. */
@JsonClass(generateAdapter = true)
data class InsightsDto(
    @Json(name = "view_count") val views: Int,
    @Json(name = "like_count") val likes: Int,
    @Json(name = "comment_count") val comments: Int,
    @Json(name = "repost_count") val reposts: Int,
    @Json(name = "save_count") val saves: Int,
    @Json(name = "share_count") val shares: Int,
    @Json(name = "shares_by_channel") val sharesByChannel: Map<String, Int>,
    @Json(name = "recent_views_by_source") val viewsBySource: Map<String, Int>,
    @Json(name = "recent_views_from_followers") val viewsFromFollowers: Int,
    @Json(name = "recent_window_days") val recentDays: Int,
)
