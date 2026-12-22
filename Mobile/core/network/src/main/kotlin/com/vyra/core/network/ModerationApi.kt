package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Url

/** What VYRA's moderators decided about someone's account or content. */
@JsonClass(generateAdapter = true)
data class DecisionDto(
    val id: String,
    val kind: String,
    @Json(name = "target_type") val targetType: String,
    val reason: String,
    /** From the moderator to the person; may be empty. */
    val note: String,
    /** The text it was about, as it was then. */
    val content: String,
    @Json(name = "expires_at") val expiresAt: String?,
    @Json(name = "reversed_at") val reversedAt: String?,
    @Json(name = "created_at") val createdAt: String,
    val appeal: AppealDto?,
    @Json(name = "can_appeal") val canAppeal: Boolean,
)

@JsonClass(generateAdapter = true)
data class AppealDto(val status: String, val message: String, @Json(name = "decision_note") val decisionNote: String)

@JsonClass(generateAdapter = true)
data class NewAppealDto(val message: String)

@JsonClass(generateAdapter = true)
data class SuspensionTokenDto(val token: String)

@JsonClass(generateAdapter = true)
data class SuspensionDto(val action: DecisionDto)

@JsonClass(generateAdapter = true)
data class SuspensionAppealDto(val token: String, val message: String)

interface ModerationApi {
    @GET
    suspend fun decisions(@Url path: String): PageDto<DecisionDto>

    @POST("api/v1/me/moderation/{id}/appeal/")
    suspend fun appeal(@Path("id") id: String, @Body body: NewAppealDto): AppealDto
}
