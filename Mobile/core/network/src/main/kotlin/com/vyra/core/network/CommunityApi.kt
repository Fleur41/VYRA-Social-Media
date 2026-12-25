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
data class ViewerMembershipDto(val role: String, val status: String)

@JsonClass(generateAdapter = true)
data class CommunityDto(
    val id: String,
    val slug: String,
    val name: String,
    val description: String,
    val rules: String,
    val topics: List<String>,
    val visibility: String,
    @Json(name = "member_count") val memberCount: Int,
    @Json(name = "created_by") val createdBy: UserDto?,
    @Json(name = "created_at") val createdAt: String,
    /** `null` when the viewer has never joined or asked to. */
    @Json(name = "viewer_membership") val viewerMembership: ViewerMembershipDto?,
)

@JsonClass(generateAdapter = true)
data class CommunityRefDto(val id: String, val slug: String, val name: String, val visibility: String)

@JsonClass(generateAdapter = true)
data class CommunityPostDto(
    val id: String,
    val community: CommunityRefDto,
    val author: UserDto,
    val body: String,
    @Json(name = "link_url") val linkUrl: String,
    @Json(name = "is_pinned") val isPinned: Boolean,
    @Json(name = "comment_count") val commentCount: Int,
    @Json(name = "created_at") val createdAt: String,
    @Json(name = "edited_at") val editedAt: String?,
    @Json(name = "is_removed") val isRemoved: Boolean,
    @Json(name = "removal_reason") val removalReason: String,
)

@JsonClass(generateAdapter = true)
data class CommunityCommentDto(
    val id: String,
    @Json(name = "post_id") val postId: String,
    val author: UserDto,
    val body: String,
    @Json(name = "created_at") val createdAt: String,
)

@JsonClass(generateAdapter = true)
data class CommunityMemberDto(
    val user: UserDto,
    val role: String,
    val status: String,
    @Json(name = "joined_at") val joinedAt: String,
    /** Only in the list of banned people. */
    @Json(name = "ban_reason") val banReason: String? = null,
)

/** Only what changed is sent, so the community's log says what it was. */
@JsonClass(generateAdapter = true)
data class CommunityChangesDto(
    val name: String?,
    val description: String?,
    val rules: String?,
    val topics: List<String>?,
    val visibility: String?,
)

@JsonClass(generateAdapter = true)
data class CommunityRoleDto(val role: String)

@JsonClass(generateAdapter = true)
data class RemoveMemberDto(val ban: Boolean, val reason: String)

@JsonClass(generateAdapter = true)
data class NewOwnerDto(val username: String)

@JsonClass(generateAdapter = true)
data class ModLogEntryDto(
    val id: String,
    val action: String,
    /** `null` once that account is deleted. */
    val actor: UserDto?,
    @Json(name = "target_user") val targetUser: UserDto?,
    val reason: String,
    /** `from` and `to` for a role, `fields` for settings. */
    val details: Map<String, Any?>,
    @Json(name = "created_at") val createdAt: String,
)

@JsonClass(generateAdapter = true)
data class NewCommunityDto(
    val slug: String,
    val name: String,
    val description: String,
    val rules: String,
    val topics: List<String>,
    val visibility: String,
)

@JsonClass(generateAdapter = true)
data class NewCommunityPostDto(val body: String, @Json(name = "link_url") val linkUrl: String)

@JsonClass(generateAdapter = true)
data class CommunityCommentBodyDto(val body: String)

@JsonClass(generateAdapter = true)
data class ReasonDto(val reason: String)

interface CommunityApi {
    /** A path from [Paths.communities] or a page's [PageDto.nextPath]. */
    @GET
    suspend fun communities(@Url path: String): PageDto<CommunityDto>

    @GET("api/v1/communities/{slug}/")
    suspend fun community(@Path("slug") slug: String): CommunityDto

    @POST("api/v1/communities/")
    suspend fun create(@Body body: NewCommunityDto): CommunityDto

    /** A private community makes it a request. */
    @POST("api/v1/communities/{slug}/join/")
    suspend fun join(@Path("slug") slug: String): CommunityDto

    /** Also withdraws a request. */
    @POST("api/v1/communities/{slug}/leave/")
    suspend fun leave(@Path("slug") slug: String): CommunityDto

    @GET
    suspend fun posts(@Url path: String): PageDto<CommunityPostDto>

    @GET("api/v1/communities/{slug}/posts/pinned/")
    suspend fun pinned(@Path("slug") slug: String): List<CommunityPostDto>

    @POST("api/v1/communities/{slug}/posts/")
    suspend fun newPost(@Path("slug") slug: String, @Body body: NewCommunityPostDto): CommunityPostDto

    @GET("api/v1/community-posts/{id}/")
    suspend fun post(@Path("id") id: String): CommunityPostDto

    @PATCH("api/v1/community-posts/{id}/")
    suspend fun editPost(@Path("id") id: String, @Body body: NewCommunityPostDto): CommunityPostDto

    /** Moderators: undoes [removePost]. */
    @POST("api/v1/community-posts/{id}/restore/")
    suspend fun restorePost(@Path("id") id: String): CommunityPostDto

    @DELETE("api/v1/community-posts/{id}/")
    suspend fun deletePost(@Path("id") id: String)

    /** Moderators: hides it from the community, in the mod log. */
    @POST("api/v1/community-posts/{id}/remove/")
    suspend fun removePost(@Path("id") id: String, @Body body: ReasonDto): CommunityPostDto

    @POST("api/v1/community-posts/{id}/pin/")
    suspend fun pin(@Path("id") id: String): CommunityPostDto

    @DELETE("api/v1/community-posts/{id}/pin/")
    suspend fun unpin(@Path("id") id: String): CommunityPostDto

    /** Oldest first. */
    @GET
    suspend fun comments(@Url path: String): PageDto<CommunityCommentDto>

    @POST("api/v1/community-posts/{id}/comments/")
    suspend fun comment(@Path("id") postId: String, @Body body: CommunityCommentBodyDto): CommunityCommentDto

    @DELETE("api/v1/community-comments/{id}/")
    suspend fun deleteComment(@Path("id") id: String)

    @POST("api/v1/community-comments/{id}/remove/")
    suspend fun removeComment(@Path("id") id: String, @Body body: ReasonDto)

    @PATCH("api/v1/communities/{slug}/")
    suspend fun update(@Path("slug") slug: String, @Body body: CommunityChangesDto): CommunityDto

    /** The owner: its posts and memberships go with it. */
    @DELETE("api/v1/communities/{slug}/")
    suspend fun delete(@Path("slug") slug: String)

    @POST("api/v1/communities/{slug}/members/{username}/role/")
    suspend fun setRole(@Path("slug") slug: String, @Path("username") username: String, @Body body: CommunityRoleDto): CommunityMemberDto

    @POST("api/v1/communities/{slug}/members/{username}/remove/")
    suspend fun removeMember(@Path("slug") slug: String, @Path("username") username: String, @Body body: RemoveMemberDto)

    @DELETE("api/v1/communities/{slug}/bans/{username}/")
    suspend fun unban(@Path("slug") slug: String, @Path("username") username: String)

    /** The owner hands it over and stays as an admin. */
    @POST("api/v1/communities/{slug}/transfer/")
    suspend fun transfer(@Path("slug") slug: String, @Body body: NewOwnerDto): CommunityDto

    @GET
    suspend fun log(@Url path: String): PageDto<ModLogEntryDto>

    /** Join requests, members or banned people: a path from [Paths]. */
    @GET
    suspend fun members(@Url path: String): PageDto<CommunityMemberDto>

    @POST("api/v1/communities/{slug}/requests/{username}/approve/")
    suspend fun approve(@Path("slug") slug: String, @Path("username") username: String)

    @POST("api/v1/communities/{slug}/requests/{username}/decline/")
    suspend fun decline(@Path("slug") slug: String, @Path("username") username: String)
}
