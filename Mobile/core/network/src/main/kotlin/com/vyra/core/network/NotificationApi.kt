package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Url

@JsonClass(generateAdapter = true)
data class NotificationDto(
    val id: String,
    val verb: String,
    /** English, for kinds this version of the app doesn't know. */
    val message: String,
    /** `null` for VYRA's own notifications. */
    val actor: UserDto?,
    @Json(name = "post_id") val postId: String?,
    @Json(name = "community_name") val communityName: String?,
    @Json(name = "community_slug") val communitySlug: String?,
    @Json(name = "community_post_id") val communityPostId: String?,
    @Json(name = "opportunity_id") val opportunityId: String?,
    @Json(name = "live_session_id") val liveSessionId: String? = null,
    @Json(name = "mission_title") val missionTitle: String?,
    @Json(name = "is_read") val isRead: Boolean,
    @Json(name = "created_at") val createdAt: String,
    @Json(name = "comment_id") val commentId: String? = null,
    /** The post's picture while it can still be seen. */
    @Json(name = "post_thumbnail_url") val postThumbnailUrl: String? = null,
    /** On follows only: none, pending or following. */
    @Json(name = "follow_state") val followState: String? = null,
)

@JsonClass(generateAdapter = true)
data class UnreadCountDto(val unread: Int)

@JsonClass(generateAdapter = true)
data class NewDeviceDto(
    val token: String,
    val platform: String,
    @Json(name = "app_version") val appVersion: String,
    val locale: String,
)

@JsonClass(generateAdapter = true)
data class DeviceDto(val id: String)

interface NotificationApi {
    @GET
    suspend fun notifications(@Url path: String): PageDto<NotificationDto>

    @GET("api/v1/notifications/unread-count/")
    suspend fun unreadCount(): UnreadCountDto

    @POST("api/v1/notifications/{id}/read/")
    suspend fun markRead(@Path("id") id: String)

    @POST("api/v1/notifications/read-all/")
    suspend fun markAllRead()

    /** Moves the phone to this account if another one used it before. */
    @POST("api/v1/devices/")
    suspend fun registerDevice(@Body body: NewDeviceDto): DeviceDto
}
