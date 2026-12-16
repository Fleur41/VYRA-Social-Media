package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.Url

@JsonClass(generateAdapter = true)
data class HashtagDto(val name: String, @Json(name = "post_count") val postCount: Int)

/** The "Top" results; the server also sends communities and posts, which the app loads elsewhere. */
@JsonClass(generateAdapter = true)
data class SearchTopDto(val users: List<UserDto>, val hashtags: List<HashtagDto>)

@JsonClass(generateAdapter = true)
data class TopicDto(val slug: String, val name: String)

/** A recent search as the phone keeps it: only what it needs to show the row again. */
@JsonClass(generateAdapter = true)
data class RecentSearchDto(
    val kind: String,
    val text: String,
    val id: String? = null,
    @Json(name = "display_name") val displayName: String? = null,
    @Json(name = "avatar_url") val avatarUrl: String? = null,
    @Json(name = "is_verified") val isVerified: Boolean = false,
)

interface SearchApi {
    @GET("api/v1/search/")
    suspend fun top(@Query("q") query: String): SearchTopDto

    @GET
    suspend fun hashtags(@Url path: String): PageDto<HashtagDto>

    @GET("api/v1/explore/topics/")
    suspend fun topics(): List<TopicDto>
}
