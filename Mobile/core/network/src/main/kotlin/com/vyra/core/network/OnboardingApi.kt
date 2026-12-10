package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH

/** The parts of the account's settings that onboarding reads and sets. Null fields aren't sent. */
@JsonClass(generateAdapter = true)
data class OnboardingSettingsDto(
    val interests: List<String>? = null,
    @Json(name = "personalization_enabled") val personalizationEnabled: Boolean? = null,
    @Json(name = "onboarding_completed") val onboardingCompleted: Boolean? = null,
)

@JsonClass(generateAdapter = true)
data class TrendingHashtagDto(val name: String)

interface OnboardingApi {
    @GET("api/v1/me/settings/")
    suspend fun settings(): OnboardingSettingsDto

    @PATCH("api/v1/me/settings/")
    suspend fun update(@Body body: OnboardingSettingsDto): OnboardingSettingsDto

    /** Hashtags that many different accounts use now. Often empty on a new server. */
    @GET("api/v1/explore/hashtags/")
    suspend fun trendingHashtags(): List<TrendingHashtagDto>
}
