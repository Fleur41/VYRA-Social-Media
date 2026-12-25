package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Url

@JsonClass(generateAdapter = true)
data class RecordingNoticeDto(val recorded: Boolean, val notice: String)

@JsonClass(generateAdapter = true)
data class LiveSessionDto(
    val id: String,
    val host: UserDto,
    val title: String,
    /** public, followers or community. */
    val audience: String,
    val community: CommunityRefDto?,
    /** scheduled, live or ended. */
    val status: String,
    @Json(name = "scheduled_for") val scheduledFor: String?,
    @Json(name = "started_at") val startedAt: String?,
    /** host, moderator, timeout or not_started; empty while on air. */
    @Json(name = "end_reason") val endReason: String,
    @Json(name = "chat_enabled") val chatEnabled: Boolean,
    @Json(name = "viewer_count") val viewerCount: Int,
    @Json(name = "peak_viewers") val peakViewers: Int,
    val recording: RecordingNoticeDto,
    /** The viewer asked to be told before it starts. Always false in socket events. */
    @Json(name = "viewer_remind") val viewerRemind: Boolean = false,
)

/** Where the video is, and a short-lived pass to it. */
@JsonClass(generateAdapter = true)
data class LiveCredentialsDto(val url: String, val token: String)

@JsonClass(generateAdapter = true)
data class LiveJoinDto(val session: LiveSessionDto, val credentials: LiveCredentialsDto)

@JsonClass(generateAdapter = true)
data class NewLiveDto(
    val title: String,
    val audience: String,
    @Json(name = "chat_enabled") val chatEnabled: Boolean,
    /** Only for a community live: its slug. */
    val community: String? = null,
    /** `null` when it starts right away. */
    @Json(name = "scheduled_for") val scheduledFor: String? = null,
)

@JsonClass(generateAdapter = true)
data class LiveTimeDto(@Json(name = "scheduled_for") val scheduledFor: String)

@JsonClass(generateAdapter = true)
data class LiveChatSettingDto(@Json(name = "chat_enabled") val chatEnabled: Boolean)

@JsonClass(generateAdapter = true)
data class LiveCommentDto(
    val id: String,
    @Json(name = "session_id") val sessionId: String,
    val author: UserDto,
    val body: String,
    @Json(name = "created_at") val createdAt: String,
)

@JsonClass(generateAdapter = true)
data class LiveCommentBodyDto(val body: String)

@JsonClass(generateAdapter = true)
data class LiveViewerDto(val user: UserDto)

interface LiveApi {
    @GET
    suspend fun lives(@Url path: String): PageDto<LiveSessionDto>

    @GET("api/v1/lives/{id}/")
    suspend fun live(@Path("id") id: String): LiveSessionDto

    @POST("api/v1/lives/")
    suspend fun create(@Body body: NewLiveDto): LiveSessionDto

    /** Only before it starts. */
    @DELETE("api/v1/lives/{id}/")
    suspend fun cancel(@Path("id") id: String)

    @PATCH("api/v1/lives/{id}/")
    suspend fun setChat(@Path("id") id: String, @Body body: LiveChatSettingDto): LiveSessionDto

    /** Only before it starts. */
    @PATCH("api/v1/lives/{id}/")
    suspend fun reschedule(@Path("id") id: String, @Body body: LiveTimeDto): LiveSessionDto

    /** The host goes on air, or back on after losing the connection. */
    @POST("api/v1/lives/{id}/start/")
    suspend fun start(@Path("id") id: String): LiveJoinDto

    @POST("api/v1/lives/{id}/end/")
    suspend fun end(@Path("id") id: String): LiveSessionDto

    /** Only for a planned live that isn't the person's own. */
    @POST("api/v1/lives/{id}/reminder/")
    suspend fun addReminder(@Path("id") id: String): LiveSessionDto

    @DELETE("api/v1/lives/{id}/reminder/")
    suspend fun removeReminder(@Path("id") id: String): LiveSessionDto

    @POST("api/v1/lives/{id}/join/")
    suspend fun join(@Path("id") id: String): LiveJoinDto

    @POST("api/v1/lives/{id}/leave/")
    suspend fun leave(@Path("id") id: String)

    @GET
    suspend fun viewers(@Url path: String): PageDto<LiveViewerDto>

    @POST("api/v1/lives/{id}/viewers/{username}/remove/")
    suspend fun removeViewer(@Path("id") id: String, @Path("username") username: String)

    @GET
    suspend fun comments(@Url path: String): PageDto<LiveCommentDto>

    @POST("api/v1/lives/{id}/comments/")
    suspend fun comment(@Path("id") id: String, @Body body: LiveCommentBodyDto): LiveCommentDto

    @DELETE("api/v1/live-comments/{id}/")
    suspend fun deleteComment(@Path("id") id: String)
}
