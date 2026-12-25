package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Url

/** A device signed in to the account. */
@JsonClass(generateAdapter = true)
data class LoginSessionDto(
    val id: String,
    @Json(name = "device_name") val deviceName: String,
    val platform: String,
    @Json(name = "app_version") val appVersion: String,
    @Json(name = "ip_address") val ipAddress: String?,
    @Json(name = "created_at") val createdAt: String,
    @Json(name = "last_seen_at") val lastSeenAt: String?,
    @Json(name = "is_current") val isCurrent: Boolean,
)

@JsonClass(generateAdapter = true)
data class SecurityEventDto(
    val id: String,
    @Json(name = "event_type") val eventType: String,
    /** Both empty when the device didn't say. */
    @Json(name = "device_name") val deviceName: String = "",
    val platform: String = "",
    @Json(name = "ip_address") val ipAddress: String?,
    @Json(name = "created_at") val createdAt: String,
)

@JsonClass(generateAdapter = true)
data class PasswordChangeDto(
    /** Left out for accounts made with Google that set their first password. */
    @Json(name = "current_password") val currentPassword: String?,
    @Json(name = "new_password") val newPassword: String,
)

@JsonClass(generateAdapter = true)
data class AccountDeleteDto(val password: String)

@JsonClass(generateAdapter = true)
data class PasswordStateDto(@Json(name = "has_password") val hasPassword: Boolean)

@JsonClass(generateAdapter = true)
data class CurrentLegalDocumentDto(
    val id: String,
    val kind: String,
    val title: String,
    val url: String,
    @Json(name = "summary_of_changes") val summaryOfChanges: String,
)

@JsonClass(generateAdapter = true)
data class LegalStatusDto(
    /** New versions to accept before using the app. */
    @Json(name = "acceptance_required") val acceptanceRequired: Boolean,
    val pending: List<CurrentLegalDocumentDto>,
    val current: List<CurrentLegalDocumentDto>,
)

@JsonClass(generateAdapter = true)
data class AcceptLegalDto(@Json(name = "document_ids") val documentIds: List<String>)

@JsonClass(generateAdapter = true)
data class NewProblemDto(
    val category: String,
    val description: String,
    @Json(name = "app_version") val appVersion: String,
    @Json(name = "device_model") val deviceModel: String,
    @Json(name = "os_version") val osVersion: String,
)

@JsonClass(generateAdapter = true)
data class ProblemDto(
    val id: String,
    val category: String,
    val description: String,
    val status: String,
    /** VYRA's answer, once there is one. */
    val reply: String,
    @Json(name = "created_at") val createdAt: String,
)

@JsonClass(generateAdapter = true)
data class ExportRequestDto(val password: String)

@JsonClass(generateAdapter = true)
data class DataExportDto(
    val id: String,
    /** pending, running, ready, failed or expired. */
    val status: String,
    @Json(name = "size_bytes") val sizeBytes: Long?,
    @Json(name = "created_at") val createdAt: String,
    @Json(name = "expires_at") val expiresAt: String?,
    /** A short-lived signed link, only while ready. */
    @Json(name = "download_url") val downloadUrl: String?,
)

/** Security, legal and support: what Settings needs from the server. */
interface SettingsApi {
    @GET("api/v1/me/sessions/")
    suspend fun sessions(): List<LoginSessionDto>

    @DELETE("api/v1/me/sessions/{id}/")
    suspend fun endSession(@Path("id") id: String)

    @GET
    suspend fun securityEvents(@Url path: String): PageDto<SecurityEventDto>

    /** Every device, this one too. */
    @POST("api/v1/auth/logout-all/")
    suspend fun logoutAll()

    /** Only `has_password` is read here. */
    @GET("api/v1/me/")
    suspend fun passwordState(): PasswordStateDto

    /** Signs out other devices; this one gets new tokens. */
    @POST("api/v1/auth/password/change/")
    suspend fun changePassword(@Body body: PasswordChangeDto): TokensDto

    @POST("api/v1/me/delete/")
    suspend fun deleteAccount(@Body body: AccountDeleteDto)

    /** 204 when there has never been one. */
    @GET("api/v1/me/export/")
    suspend fun latestExport(): Response<DataExportDto>

    @POST("api/v1/me/export/")
    suspend fun requestExport(@Body body: ExportRequestDto): DataExportDto

    @GET("api/v1/me/legal/")
    suspend fun legal(): LegalStatusDto

    @POST("api/v1/me/legal/accept/")
    suspend fun acceptLegal(@Body body: AcceptLegalDto)

    @POST("api/v1/support/problems/")
    suspend fun reportProblem(@Body body: NewProblemDto): ProblemDto

    @GET
    suspend fun problems(@Url path: String): PageDto<ProblemDto>
}
