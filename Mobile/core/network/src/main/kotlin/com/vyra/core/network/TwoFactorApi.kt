package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST

@JsonClass(generateAdapter = true)
data class TwoFactorStatusDto(
    val enabled: Boolean,
    /** Staff and moderators must have it on. */
    val required: Boolean,
    @Json(name = "recovery_codes_left") val recoveryCodesLeft: Int,
)

@JsonClass(generateAdapter = true)
data class TwoFactorPasswordDto(val password: String)

@JsonClass(generateAdapter = true)
data class TwoFactorSetupDto(
    val secret: String,
    /** Opens an authenticator app with the key filled in. */
    @Json(name = "otpauth_uri") val otpauthUri: String,
)

@JsonClass(generateAdapter = true)
data class TwoFactorCodeDto(val code: String)

@JsonClass(generateAdapter = true)
data class TwoFactorConfirmedDto(
    @Json(name = "recovery_codes") val recoveryCodes: List<String>,
    val access: String,
    val refresh: String,
)

@JsonClass(generateAdapter = true)
data class TwoFactorDisableDto(val password: String, val code: String)

@JsonClass(generateAdapter = true)
data class RecoveryCodesDto(@Json(name = "recovery_codes") val recoveryCodes: List<String>)

/** Turning two-factor authentication on and off. The code step of signing in is in [PublicApi]. */
interface TwoFactorApi {
    @GET("api/v1/me/2fa/")
    suspend fun status(): TwoFactorStatusDto

    /** A new key each time; nothing is on until [confirm]. */
    @POST("api/v1/me/2fa/setup/")
    suspend fun setUp(@Body body: TwoFactorPasswordDto): TwoFactorSetupDto

    /** Turns it on, with new tokens for this device. */
    @POST("api/v1/me/2fa/confirm/")
    suspend fun confirm(@Body body: TwoFactorCodeDto): TwoFactorConfirmedDto

    @POST("api/v1/me/2fa/disable/")
    suspend fun disable(@Body body: TwoFactorDisableDto)

    /** The old codes stop working. Only takes an authenticator code, not a recovery code. */
    @POST("api/v1/me/2fa/recovery-codes/")
    suspend fun newRecoveryCodes(@Body body: TwoFactorCodeDto): RecoveryCodesDto
}
