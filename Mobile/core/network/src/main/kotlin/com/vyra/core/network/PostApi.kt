package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Url

@JsonClass(generateAdapter = true)
data class PageDto<T>(val next: String?, val results: List<T>) {
    /**
     * The next page without its scheme and host, so the session's token only ever goes to the
     * server the app was built for.
     */
    val nextPath: String?
        get() = next?.toHttpUrlOrNull()?.let { url ->
            url.encodedPath + url.encodedQuery?.let { "?$it" }.orEmpty()
        }
}

@JsonClass(generateAdapter = true)
data class UserDto(
    val id: String,
    val username: String,
    @Json(name = "display_name") val displayName: String,
    @Json(name = "avatar_url") val avatarUrl: String?,
    @Json(name = "is_verified") val isVerified: Boolean,
)

@JsonClass(generateAdapter = true)
data class MentionDto(val username: String)

/** A tag on a post. [x] and [y] are 0–1 on the photo [mediaId]; all three are null for a tag on the whole post. */
@JsonClass(generateAdapter = true)
data class PostTagDto(
    val user: UserDto,
    @Json(name = "media_id") val mediaId: String?,
    val x: Float?,
    val y: Float?,
)

@JsonClass(generateAdapter = true)
data class NewTagDto(
    val username: String,
    @Json(name = "media_id") val mediaId: String?,
    val x: Float?,
    val y: Float?,
)

@JsonClass(generateAdapter = true)
data class RenditionDto(val label: String, val url: String?)

// Posts cached by older versions of the app don't have the newer fields, so those need defaults.
@JsonClass(generateAdapter = true)
data class AltTextEditDto(@Json(name = "alt_text") val altText: String)

@JsonClass(generateAdapter = true)
data class MediaDto(
    val id: String,
    val url: String?,
    @Json(name = "thumbnail_url") val thumbnailUrl: String?,
    @Json(name = "media_type") val mediaType: String,
    @Json(name = "alt_text") val altText: String,
    val width: Int?,
    val height: Int?,
    @Json(name = "processing_status") val processingStatus: String = "ready",
    @Json(name = "processing_error") val processingError: String = "",
    val renditions: List<RenditionDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class OriginalPostDto(
    val id: String,
    val author: UserDto,
    val caption: String,
    val media: List<MediaDto>,
    @Json(name = "created_at") val createdAt: String,
)

@JsonClass(generateAdapter = true)
data class PostDto(
    val id: String,
    /** "post" or "reel". */
    val kind: String = "post",
    val author: UserDto,
    val caption: String,
    val mentions: List<MentionDto>,
    val media: List<MediaDto>,
    @Json(name = "repost_of") val repostOf: OriginalPostDto?,
    @Json(name = "comments_enabled") val commentsEnabled: Boolean,
    @Json(name = "location_name") val locationName: String,
    @Json(name = "like_count") val likeCount: Int,
    @Json(name = "liked_by") val likedBy: List<UserDto>,
    @Json(name = "comment_count") val commentCount: Int,
    @Json(name = "repost_count") val repostCount: Int = 0,
    /** Only for the author's own posts. */
    @Json(name = "share_count") val shareCount: Int? = null,
    /** Reels: everyone. Posts: only the author. */
    @Json(name = "view_count") val viewCount: Int? = null,
    @Json(name = "viewer_has_reposted") val viewerHasReposted: Boolean = false,
    @Json(name = "can_repost") val canRepost: Boolean = false,
    @Json(name = "viewer_has_liked") val viewerHasLiked: Boolean,
    @Json(name = "viewer_has_saved") val viewerHasSaved: Boolean,
    @Json(name = "viewer_follows_author") val viewerFollowsAuthor: Boolean = false,
    @Json(name = "is_own") val isOwn: Boolean,
    @Json(name = "edited_at") val editedAt: String?,
    @Json(name = "created_at") val createdAt: String,
    /** A reel's sound, with who made it. */
    val audio: SoundDto? = null,
    /** People tagged, once they allow it. */
    val tags: List<PostTagDto> = emptyList(),
    val visibility: String = "public",
    @Json(name = "is_archived") val isArchived: Boolean = false,
    @Json(name = "allow_downloads") val allowDownloads: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class SoundDto(
    val id: String,
    val title: String,
    val creator: UserDto,
    @Json(name = "original_reel_id") val originalReelId: String? = null,
    @Json(name = "allow_reuse") val allowReuse: Boolean,
    @Json(name = "allow_download") val allowDownload: Boolean,
    @Json(name = "use_count") val useCount: Int,
)

/** Only the creator may change a sound. Missing fields stay as they are. */
@JsonClass(generateAdapter = true)
data class SoundChangeDto(
    @Json(name = "allow_reuse") val allowReuse: Boolean? = null,
    @Json(name = "allow_download") val allowDownload: Boolean? = null,
)

@JsonClass(generateAdapter = true)
data class NewPostDto(
    val caption: String,
    @Json(name = "media_ids") val mediaIds: List<String>,
    val visibility: String,
    @Json(name = "comments_enabled") val commentsEnabled: Boolean,
    @Json(name = "allow_downloads") val allowDownloads: Boolean = false,
    @Json(name = "location_name") val locationName: String = "",
    val tags: List<NewTagDto> = emptyList(),
    /** Sending the same one again never makes a second post. */
    @Json(name = "client_id") val clientId: String = "",
)

/** Null fields aren't sent and stay as they are. */
@JsonClass(generateAdapter = true)
data class PostEditDto(
    val caption: String?,
    val visibility: String?,
    @Json(name = "comments_enabled") val commentsEnabled: Boolean?,
    @Json(name = "allow_downloads") val allowDownloads: Boolean?,
    @Json(name = "location_name") val locationName: String?,
    /** Replaces everyone tagged, people who haven't approved yet included. */
    val tags: List<NewTagDto>?,
    @Json(name = "is_archived") val isArchived: Boolean? = null,
    /** Everything the post shows, in order; what is left out is deleted. */
    @Json(name = "media_ids") val mediaIds: List<String>? = null,
)

@JsonClass(generateAdapter = true)
data class NewReelDto(
    @Json(name = "media_id") val mediaId: String,
    val caption: String,
    val visibility: String,
    @Json(name = "comments_enabled") val commentsEnabled: Boolean,
    @Json(name = "allow_downloads") val allowDownloads: Boolean = false,
    /** Another reel's sound to use instead of the video's own. */
    @Json(name = "audio_id") val audioId: String? = null,
    /** For the video's own sound, whether others may use it. */
    @Json(name = "allow_audio_reuse") val allowAudioReuse: Boolean = true,
    val tags: List<NewTagDto> = emptyList(),
    /** Sending the same one again never makes a second post. */
    @Json(name = "client_id") val clientId: String = "",
)

@JsonClass(generateAdapter = true)
data class ViewsDto(@Json(name = "post_ids") val postIds: List<String>, val source: String)

@JsonClass(generateAdapter = true)
data class RepostStateDto(@Json(name = "repost_count") val repostCount: Int)

@JsonClass(generateAdapter = true)
data class LikeStateDto(val liked: Boolean, @Json(name = "like_count") val likeCount: Int)

@JsonClass(generateAdapter = true)
data class CommentDto(
    val id: String,
    val author: UserDto,
    val body: String,
    val mentions: List<MentionDto>,
    @Json(name = "reply_count") val replyCount: Int,
    @Json(name = "created_at") val createdAt: String,
    @Json(name = "can_delete") val canDelete: Boolean,
    @Json(name = "like_count") val likeCount: Int = 0,
    @Json(name = "viewer_has_liked") val viewerHasLiked: Boolean = false,
    /** These two are for the post's author, about people they restricted. */
    @Json(name = "needs_approval") val needsApproval: Boolean = false,
    @Json(name = "pending_reply_count") val pendingReplyCount: Int = 0,
)

/** A comment of the signed-in person, with what its post looks like. */
@JsonClass(generateAdapter = true)
data class MyCommentDto(
    val id: String,
    @Json(name = "post_id") val postId: String,
    @Json(name = "parent_id") val parentId: String?,
    val body: String,
    @Json(name = "reply_count") val replyCount: Int,
    @Json(name = "like_count") val likeCount: Int,
    @Json(name = "created_at") val createdAt: String,
    @Json(name = "post_author") val postAuthor: UserDto,
    /** `null` for a post without a picture. */
    @Json(name = "post_thumbnail_url") val thumbnailUrl: String?,
)

/** At most 100 at once. */
@JsonClass(generateAdapter = true)
data class PostIdsDto(@Json(name = "post_ids") val postIds: List<String>)

/** At most 100 at once. */
@JsonClass(generateAdapter = true)
data class CommentIdsDto(@Json(name = "comment_ids") val commentIds: List<String>)

@JsonClass(generateAdapter = true)
data class RemovedDto(val removed: Int)

@JsonClass(generateAdapter = true)
data class NewCommentDto(val body: String, @Json(name = "parent_id") val parentId: String?)

interface PostApi {
    /** Any list of posts: a path from [Paths] or a page's [PageDto.nextPath]. */
    @GET
    suspend fun posts(@Url path: String): PageDto<PostDto>

    @GET("api/v1/audio/{id}/")
    suspend fun sound(@Path("id") id: String): SoundDto

    @PATCH("api/v1/audio/{id}/")
    suspend fun changeSound(@Path("id") id: String, @Body body: SoundChangeDto): SoundDto

    @GET("api/v1/posts/{id}/")
    suspend fun post(@Path("id") id: String): PostDto

    @PATCH("api/v1/posts/{id}/")
    suspend fun edit(@Path("id") id: String, @Body body: PostEditDto): PostDto

    @DELETE("api/v1/posts/{id}/")
    suspend fun delete(@Path("id") id: String)

    @POST("api/v1/media/")
    suspend fun upload(@Body body: RequestBody): MediaDto

    @PATCH("api/v1/media/{id}/")
    suspend fun describe(@Path("id") id: String, @Body body: AltTextEditDto): MediaDto

    @POST("api/v1/posts/")
    suspend fun create(@Body body: NewPostDto): PostDto

    @POST("api/v1/reels/create/")
    suspend fun createReel(@Body body: NewReelDto): PostDto

    @POST("api/v1/views/")
    suspend fun recordViews(@Body body: ViewsDto)

    @POST("api/v1/posts/{id}/like/")
    suspend fun like(@Path("id") id: String): LikeStateDto

    @POST("api/v1/posts/{id}/repost/")
    suspend fun repost(@Path("id") id: String): PostDto

    @DELETE("api/v1/posts/{id}/repost/")
    suspend fun unrepost(@Path("id") id: String): RepostStateDto

    @DELETE("api/v1/posts/{id}/like/")
    suspend fun unlike(@Path("id") id: String): LikeStateDto

    @POST("api/v1/posts/{id}/save/")
    suspend fun save(@Path("id") id: String)

    @DELETE("api/v1/posts/{id}/save/")
    suspend fun unsave(@Path("id") id: String)

    @POST("api/v1/posts/{id}/hide/")
    suspend fun hide(@Path("id") id: String)

    @DELETE("api/v1/posts/{id}/hide/")
    suspend fun unhide(@Path("id") id: String)

    @POST("api/v1/me/activity/likes/remove/")
    suspend fun removeLikes(@Body body: PostIdsDto): RemovedDto

    @DELETE("api/v1/me/activity/viewed/")
    suspend fun clearViewed(): RemovedDto

    @GET
    suspend fun myComments(@Url path: String): PageDto<MyCommentDto>

    @POST("api/v1/me/activity/comments/remove/")
    suspend fun removeComments(@Body body: CommentIdsDto): RemovedDto

    @GET
    suspend fun comments(@Url path: String): PageDto<CommentDto>

    @POST("api/v1/posts/{id}/comments/")
    suspend fun comment(@Path("id") postId: String, @Body body: NewCommentDto): CommentDto

    @DELETE("api/v1/comments/{id}/")
    suspend fun deleteComment(@Path("id") id: String)

    @POST("api/v1/comments/{id}/approve/")
    suspend fun approveComment(@Path("id") id: String): CommentDto

    @POST("api/v1/comments/{id}/like/")
    suspend fun likeComment(@Path("id") id: String): LikeStateDto

    @DELETE("api/v1/comments/{id}/like/")
    suspend fun unlikeComment(@Path("id") id: String): LikeStateDto
}

/** First pages of lists. Usernames and ids only contain characters that are safe in a path. */
object Paths {
    fun soundReels(id: String) = "api/v1/audio/$id/reels/"
    const val HOME = "api/v1/feed/?refresh=1"
    const val REELS = "api/v1/reels/?refresh=1"
    const val CHATS = "api/v1/conversations/"
    const val CHAT_REQUESTS = "api/v1/conversations/?box=requests"
    const val NOTIFICATIONS = "api/v1/notifications/"
    const val AURI_SESSIONS = "api/v1/auri/sessions/"
    const val MY_MISSIONS = "api/v1/me/missions/"
    const val MY_OPPORTUNITIES = "api/v1/me/opportunities/"
    const val SAVED_OPPORTUNITIES = "api/v1/me/opportunities/saved/"
    const val MY_DECISIONS = "api/v1/me/moderation/"
    const val SECURITY_EVENTS = "api/v1/me/security-events/"
    const val MY_PROBLEMS = "api/v1/me/problems/"
    const val TRENDING_POSTS = "api/v1/explore/trending/"
    const val EXPLORE = "api/v1/explore/"
    const val EXPLORE_REELS = "api/v1/explore/reels/"
    fun exploreTopic(slug: String) = "api/v1/explore/topics/$slug/"
    fun hashtagPosts(name: String) = "api/v1/hashtags/${encode(name)}/posts/"
    fun searchPosts(query: String) = "api/v1/search/posts/?q=" + encode(query)
    fun searchHashtags(query: String) = "api/v1/search/hashtags/?q=" + encode(query)

    /** On air, or planned; [community] is a slug. */
    fun lives(planned: Boolean, community: String?) =
        "api/v1/lives/?status=" + (if (planned) "scheduled" else "live") + community?.let { "&community=" + encode(it) }.orEmpty()

    fun liveComments(id: String) = "api/v1/lives/$id/comments/"
    fun liveViewers(id: String) = "api/v1/lives/$id/viewers/"
    const val BLOCKED = "api/v1/me/blocked/"
    const val MUTED = "api/v1/me/muted/"
    const val RESTRICTED = "api/v1/me/restricted/"
    const val CLOSE_FRIENDS = "api/v1/me/close-friends/"
    const val STORY_HIDDEN = "api/v1/me/story-hidden/"
    const val FOLLOW_REQUESTS = "api/v1/me/follow-requests/"
    const val ARCHIVE = "api/v1/me/archive/"
    const val SAVED = "api/v1/me/saved/"
    const val MY_LIKES = "api/v1/me/activity/likes/"
    const val MY_COMMENTS = "api/v1/me/activity/comments/"
    const val VIEWED = "api/v1/me/activity/viewed/"
    const val NOT_INTERESTED = "api/v1/me/activity/not-interested/"
    const val PENDING_TAGS = "api/v1/me/tags/pending/"
    fun userPosts(username: String) = "api/v1/users/$username/posts/"
    fun userReels(username: String) = "api/v1/users/$username/posts/?kind=reel"
    fun userTagged(username: String) = "api/v1/users/$username/tagged/"
    fun comments(postId: String) = "api/v1/posts/$postId/comments/"
    fun replies(commentId: String) = "api/v1/comments/$commentId/replies/"
    fun stories(username: String) = "api/v1/users/$username/stories/"
    fun storyViewers(storyId: String) = "api/v1/stories/$storyId/viewers/"
    const val STORY_ARCHIVE = "api/v1/me/stories/archive/"
    fun messages(conversationId: String) = "api/v1/conversations/$conversationId/messages/"
    fun auriMessages(sessionId: String) = "api/v1/auri/sessions/$sessionId/messages/"
    fun communities(query: String = "", mine: Boolean = false) = "api/v1/communities/" +
        listOfNotNull(query.trim().takeIf { it.isNotEmpty() }?.let { "q=" + encode(it) }, "mine=1".takeIf { mine })
            .joinToString("&").let { if (it.isEmpty()) "" else "?$it" }
    /** Open listings that haven't finished, matching [query] and of [kind] when given. */
    fun opportunities(query: String = "", kind: String? = null) = "api/v1/opportunities/" +
        listOfNotNull(query.trim().takeIf { it.isNotEmpty() }?.let { "q=" + encode(it) }, kind?.let { "kind=" + encode(it) })
            .joinToString("&").let { if (it.isEmpty()) "" else "?$it" }
    fun opportunityResponses(id: String) = "api/v1/opportunities/$id/responses/"
    fun communityPosts(slug: String) = "api/v1/communities/$slug/posts/"
    fun removedCommunityPosts(slug: String) = communityPosts(slug) + "?removed=true"
    fun communityComments(postId: String) = "api/v1/community-posts/$postId/comments/"
    fun joinRequests(slug: String) = "api/v1/communities/$slug/requests/"
    /** Newest first; [team] is only those who run it. */
    fun communityMembers(slug: String, query: String = "", team: Boolean = false) = "api/v1/communities/$slug/members/" +
        listOfNotNull(query.trim().takeIf { it.isNotEmpty() }?.let { "q=" + encode(it) }, "role=team".takeIf { team })
            .joinToString("&").let { if (it.isEmpty()) "" else "?$it" }
    fun communityBans(slug: String) = "api/v1/communities/$slug/bans/"
    fun communityLog(slug: String) = "api/v1/communities/$slug/mod-log/"
    fun followers(username: String) = "api/v1/users/$username/followers/"
    fun following(username: String) = "api/v1/users/$username/following/"
}

private fun encode(value: String): String = java.net.URLEncoder.encode(value, Charsets.UTF_8.name())

fun jpegUpload(bytes: ByteArray, altText: String): RequestBody =
    form("file", bytes).addFormDataPart("alt_text", altText).build()

fun videoUpload(video: RequestBody, altText: String): RequestBody =
    form("file", video).addFormDataPart("alt_text", altText).build()

fun avatarUpload(bytes: ByteArray): RequestBody = form("avatar", bytes).build()

internal fun form(field: String, jpeg: ByteArray) = MultipartBody.Builder()
    .setType(MultipartBody.FORM)
    .addFormDataPart(field, "photo.jpg", jpeg.toRequestBody("image/jpeg".toMediaType()))

internal fun form(field: String, video: RequestBody): MultipartBody.Builder {
    // The server checks that the name's ending fits the type.
    val ending = when (video.contentType()?.subtype) {
        "quicktime" -> "mov"
        "webm" -> "webm"
        else -> "mp4"
    }
    return MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart(field, "video.$ending", video)
}
