package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Url

/** A tag of the signed-in person that others don't see yet. */
@JsonClass(generateAdapter = true)
data class PendingTagDto(
    val id: String,
    @Json(name = "post_id") val postId: String,
    /** `null` for a post without a picture. */
    @Json(name = "post_thumbnail_url") val thumbnailUrl: String?,
    @Json(name = "tagged_by") val taggedBy: UserDto,
    @Json(name = "created_at") val createdAt: String,
)

/** A tag as the post's author sees it: [status] is "pending" until the person approves it. */
@JsonClass(generateAdapter = true)
data class TagDetailDto(
    val user: UserDto,
    @Json(name = "media_id") val mediaId: String?,
    val x: Float?,
    val y: Float?,
    val status: String,
)

interface TagApi {
    @GET("api/v1/posts/{post}/tags/")
    suspend fun tagsOf(@Path("post") postId: String): List<TagDetailDto>

    @GET
    suspend fun pending(@Url path: String): PageDto<PendingTagDto>

    @POST("api/v1/posts/{post}/tags/me/approve/")
    suspend fun approve(@Path("post") postId: String)

    /** Up to ten people who can be tagged by this person, people they follow first. */
    @GET("api/v1/mentions/suggest/?for=tag")
    suspend fun suggest(@Query("q") query: String): List<UserDto>

    /** For good: the author can't tag this person in that post again. */
    @DELETE("api/v1/posts/{post}/tags/me/")
    suspend fun remove(@Path("post") postId: String)
}
