package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.Body
import retrofit2.http.POST

@JsonClass(generateAdapter = true)
data class CaptionRequestDto(val description: String, val tone: String, val language: String)

@JsonClass(generateAdapter = true)
data class CaptionsDto(val captions: List<String>, val hashtags: List<String>)

@JsonClass(generateAdapter = true)
data class IdeasRequestDto(val topic: String, val days: Int, val language: String)

@JsonClass(generateAdapter = true)
data class IdeaDto(val day: Int, val title: String, val description: String, val format: String = "")

@JsonClass(generateAdapter = true)
data class IdeasDto(val ideas: List<IdeaDto>)

@JsonClass(generateAdapter = true)
data class AltTextRequestDto(@Json(name = "media_id") val mediaId: String, val language: String)

@JsonClass(generateAdapter = true)
data class AltTextDto(@Json(name = "alt_text") val altText: String)

/** AURI's one-shot helpers for making posts. */
interface AuriToolsApi {
    @POST("api/v1/auri/tools/captions/")
    suspend fun captions(@Body body: CaptionRequestDto): CaptionsDto

    @POST("api/v1/auri/tools/ideas/")
    suspend fun ideas(@Body body: IdeasRequestDto): IdeasDto

    @POST("api/v1/auri/tools/alt-text/")
    suspend fun altText(@Body body: AltTextRequestDto): AltTextDto
}
