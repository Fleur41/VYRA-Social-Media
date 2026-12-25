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

/** Who is behind a listing, so people can judge it before responding. */
@JsonClass(generateAdapter = true)
data class ProvenanceDto(
    val organizer: UserDto,
    @Json(name = "organizer_joined_at") val organizerJoinedAt: String,
    @Json(name = "organizer_verified") val organizerVerified: Boolean,
    val community: CommunityRefDto?,
    @Json(name = "external_domain") val externalDomain: String?,
)

@JsonClass(generateAdapter = true)
data class OpportunityDto(
    val id: String,
    val kind: String,
    val title: String,
    val description: String,
    val topics: List<String>,
    @Json(name = "location_type") val locationType: String,
    @Json(name = "location_text") val locationText: String,
    /** IANA, such as "Africa/Nairobi": the listing's own times are in it. */
    val timezone: String,
    @Json(name = "starts_at") val startsAt: String?,
    @Json(name = "ends_at") val endsAt: String?,
    @Json(name = "apply_by") val applyBy: String?,
    @Json(name = "is_paid") val isPaid: Boolean,
    val compensation: String,
    @Json(name = "external_url") val externalUrl: String,
    @Json(name = "accessibility_notes") val accessibilityNotes: String,
    val status: String,
    @Json(name = "removal_reason") val removalReason: String,
    @Json(name = "response_count") val responseCount: Int,
    @Json(name = "created_at") val createdAt: String,
    val provenance: ProvenanceDto,
    /** English, from the server. */
    @Json(name = "safety_notice") val safetyNotice: String,
    @Json(name = "viewer_saved") val viewerSaved: Boolean,
    /** Whether a reminder was asked for when saving. */
    @Json(name = "viewer_remind") val viewerRemind: Boolean = false,
    @Json(name = "viewer_responded") val viewerResponded: Boolean,
)

@JsonClass(generateAdapter = true)
data class SavedOpportunityDto(val opportunity: OpportunityDto, val remind: Boolean)

@JsonClass(generateAdapter = true)
data class OpportunityResponseDto(
    val id: String,
    val user: UserDto,
    val message: String,
    @Json(name = "created_at") val createdAt: String,
)

/** A new listing, or all of one that was edited. A date that's `null` is sent, to take it away: see [SendNulls]. */
@JsonClass(generateAdapter = true)
data class NewOpportunityDto(
    val kind: String,
    val title: String,
    val description: String,
    val topics: List<String>,
    @Json(name = "location_type") val locationType: String,
    @Json(name = "location_text") val locationText: String,
    val timezone: String,
    @Json(name = "starts_at") val startsAt: String?,
    @Json(name = "ends_at") val endsAt: String?,
    @Json(name = "apply_by") val applyBy: String?,
    @Json(name = "is_paid") val isPaid: Boolean,
    val compensation: String,
    @Json(name = "external_url") val externalUrl: String,
    @Json(name = "accessibility_notes") val accessibilityNotes: String,
)

@JsonClass(generateAdapter = true)
data class SaveOpportunityDto(val remind: Boolean)

@JsonClass(generateAdapter = true)
data class RespondDto(val message: String)

interface OpportunityApi {
    /** A path from [Paths.opportunities], [Paths.MY_OPPORTUNITIES] or a page's [PageDto.nextPath]. */
    @GET
    suspend fun opportunities(@Url path: String): PageDto<OpportunityDto>

    @GET
    suspend fun saved(@Url path: String): PageDto<SavedOpportunityDto>

    @GET("api/v1/opportunities/{id}/")
    suspend fun opportunity(@Path("id") id: String): OpportunityDto

    @POST("api/v1/opportunities/")
    suspend fun create(@Body body: NewOpportunityDto): OpportunityDto

    @PATCH("api/v1/opportunities/{id}/")
    suspend fun update(@Path("id") id: String, @Body body: NewOpportunityDto): OpportunityDto

    @DELETE("api/v1/opportunities/{id}/")
    suspend fun delete(@Path("id") id: String)

    @POST("api/v1/opportunities/{id}/close/")
    suspend fun close(@Path("id") id: String): OpportunityDto

    @POST("api/v1/opportunities/{id}/reopen/")
    suspend fun reopen(@Path("id") id: String): OpportunityDto

    @POST("api/v1/opportunities/{id}/save/")
    suspend fun save(@Path("id") id: String, @Body body: SaveOpportunityDto): OpportunityDto

    @DELETE("api/v1/opportunities/{id}/save/")
    suspend fun unsave(@Path("id") id: String): OpportunityDto

    /** Only the organizer sees the note. */
    @POST("api/v1/opportunities/{id}/respond/")
    suspend fun respond(@Path("id") id: String, @Body body: RespondDto): OpportunityDto

    @DELETE("api/v1/opportunities/{id}/respond/")
    suspend fun withdraw(@Path("id") id: String): OpportunityDto

    /** The organizer's: who is interested. */
    @GET
    suspend fun responses(@Url path: String): PageDto<OpportunityResponseDto>
}
