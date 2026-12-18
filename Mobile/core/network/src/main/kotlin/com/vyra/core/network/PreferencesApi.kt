package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH

/** The account's settings that Settings shows. Null fields aren't sent. */
@JsonClass(generateAdapter = true)
data class PreferencesDto(
    @Json(name = "allow_mentions_from") val allowMentionsFrom: String? = null,
    @Json(name = "allow_tags_from") val allowTagsFrom: String? = null,
    @Json(name = "review_tags") val reviewTags: Boolean? = null,
    @Json(name = "allow_message_requests") val allowMessageRequests: Boolean? = null,
    @Json(name = "read_receipts_enabled") val readReceiptsEnabled: Boolean? = null,
    val interests: List<String>? = null,
    @Json(name = "personalization_enabled") val personalizationEnabled: Boolean? = null,
    @Json(name = "app_language") val appLanguage: String? = null,
    @Json(name = "translation_target_language") val translationLanguage: String? = null,
)

/** [name] is in the language itself. */
@JsonClass(generateAdapter = true)
data class LanguageDto(val code: String, val name: String)

interface PreferencesApi {
    @GET("api/v1/me/settings/")
    suspend fun preferences(): PreferencesDto

    @PATCH("api/v1/me/settings/")
    suspend fun update(@Body body: PreferencesDto): PreferencesDto

    /** What text can be translated into. */
    @GET("api/v1/languages/")
    suspend fun languages(): List<LanguageDto>
}
