package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Url

@JsonClass(generateAdapter = true)
data class RelationshipDto(
    @Json(name = "follow_status") val followStatus: String,
    @Json(name = "follows_you") val followsYou: Boolean,
    @Json(name = "is_blocked") val isBlocked: Boolean,
    @Json(name = "is_muted") val isMuted: Boolean = false,
    @Json(name = "is_restricted") val isRestricted: Boolean = false,
    @Json(name = "is_close_friend") val isCloseFriend: Boolean = false,
    @Json(name = "is_story_hidden") val isStoryHidden: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class ProfileDto(
    val id: String,
    val username: String,
    @Json(name = "display_name") val displayName: String,
    @Json(name = "avatar_url") val avatarUrl: String?,
    @Json(name = "is_verified") val isVerified: Boolean,
    val bio: String,
    val website: String,
    val location: String,
    @Json(name = "is_private") val isPrivate: Boolean,
    @Json(name = "posts_count") val postsCount: Int,
    @Json(name = "followers_count") val followersCount: Int,
    @Json(name = "following_count") val followingCount: Int,
    /** `null` on your own profile. */
    val relationship: RelationshipDto?,
    @Json(name = "can_view_content") val canViewContent: Boolean,
)

@JsonClass(generateAdapter = true)
data class EdgeDto(
    val user: UserDto,
    /** Whether you follow them: only in followers and following lists. */
    @Json(name = "follow_status") val followStatus: String? = null,
)

@JsonClass(generateAdapter = true)
data class FollowStatusDto(@Json(name = "follow_status") val followStatus: String)

@JsonClass(generateAdapter = true)
data class NewReportDto(
    @Json(name = "target_type") val targetType: String,
    @Json(name = "target_id") val targetId: String,
    val reason: String,
    val details: String,
)

@JsonClass(generateAdapter = true)
data class ReportDto(val id: String)

interface PeopleApi {
    @GET("api/v1/users/{username}/")
    suspend fun profile(@Path("username") username: String): ProfileDto

    @GET("api/v1/users/")
    suspend fun search(@Query("search") query: String): PageDto<UserDto>

    @GET
    suspend fun searchPage(@Url path: String): PageDto<UserDto>

    /** Followers, following, follow requests, or one of your own lists, such as blocked people or close friends. */
    @GET
    suspend fun edges(@Url path: String): PageDto<EdgeDto>

    @POST("api/v1/users/{username}/follow/")
    suspend fun follow(@Path("username") username: String): FollowStatusDto

    @DELETE("api/v1/users/{username}/follow/")
    suspend fun unfollow(@Path("username") username: String): FollowStatusDto

    @POST("api/v1/users/{username}/block/")
    suspend fun block(@Path("username") username: String)

    @DELETE("api/v1/users/{username}/block/")
    suspend fun unblock(@Path("username") username: String)

    @POST("api/v1/users/{username}/mute/")
    suspend fun mute(@Path("username") username: String)

    @DELETE("api/v1/users/{username}/mute/")
    suspend fun unmute(@Path("username") username: String)

    @POST("api/v1/users/{username}/restrict/")
    suspend fun restrict(@Path("username") username: String)

    @DELETE("api/v1/users/{username}/restrict/")
    suspend fun unrestrict(@Path("username") username: String)

    @POST("api/v1/users/{username}/close-friend/")
    suspend fun addCloseFriend(@Path("username") username: String)

    @DELETE("api/v1/users/{username}/close-friend/")
    suspend fun removeCloseFriend(@Path("username") username: String)

    @POST("api/v1/users/{username}/hide-story/")
    suspend fun hideStory(@Path("username") username: String)

    @DELETE("api/v1/users/{username}/hide-story/")
    suspend fun unhideStory(@Path("username") username: String)

    @POST("api/v1/reports/")
    suspend fun report(@Body body: NewReportDto): ReportDto

    @DELETE("api/v1/me/followers/{username}/")
    suspend fun removeFollower(@Path("username") username: String)

    @POST("api/v1/me/follow-requests/{username}/accept/")
    suspend fun acceptRequest(@Path("username") username: String)

    @POST("api/v1/me/follow-requests/{username}/reject/")
    suspend fun rejectRequest(@Path("username") username: String)
}
