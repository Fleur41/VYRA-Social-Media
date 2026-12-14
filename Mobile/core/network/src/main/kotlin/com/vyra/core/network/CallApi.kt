package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Url

@JsonClass(generateAdapter = true)
data class CallParticipantDto(
    val user: UserDto,
    /** invited, joined, declined or left. */
    val state: String,
)

@JsonClass(generateAdapter = true)
data class CallDto(
    val id: String,
    @Json(name = "conversation_id") val conversationId: String,
    /** audio or video. */
    val kind: String,
    /** ringing, active, ended, missed or declined. */
    val status: String,
    val initiator: UserDto?,
    val participants: List<CallParticipantDto>,
    @Json(name = "duration_seconds") val durationSeconds: Int? = null,
    @Json(name = "created_at") val createdAt: String = "",
)

@JsonClass(generateAdapter = true)
data class NewCallDto(val kind: String)

@JsonClass(generateAdapter = true)
data class IceServerDto(
    val urls: List<String>,
    val username: String? = null,
    val credential: String? = null,
)

@JsonClass(generateAdapter = true)
data class IceConfigDto(
    @Json(name = "ice_servers") val iceServers: List<IceServerDto>,
    /** Without a relay, calls fail on some networks. */
    @Json(name = "turn_configured") val turnConfigured: Boolean,
)

interface CallApi {
    /** 409 if the chat already has a call going. */
    @POST("api/v1/conversations/{id}/calls/")
    suspend fun start(@Path("id") conversationId: String, @Body body: NewCallDto): CallDto

    /** This person's calls, newest first. */
    @GET
    suspend fun history(@Url path: String): PageDto<CallDto>

    @GET("api/v1/calls/{id}/")
    suspend fun call(@Path("id") id: String): CallDto

    @POST("api/v1/calls/{id}/accept/")
    suspend fun accept(@Path("id") id: String): CallDto

    @POST("api/v1/calls/{id}/decline/")
    suspend fun decline(@Path("id") id: String): CallDto

    /** Hangs up, or cancels a call nobody has answered yet. */
    @POST("api/v1/calls/{id}/leave/")
    suspend fun leave(@Path("id") id: String): CallDto

    @GET("api/v1/calls/ice-servers/")
    suspend fun iceServers(): IceConfigDto
}
