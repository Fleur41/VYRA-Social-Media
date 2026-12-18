package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST

@JsonClass(generateAdapter = true)
data class PendingEmailDto(val email: String)

@JsonClass(generateAdapter = true)
data class EmailStateDto(
    val email: String,
    @Json(name = "email_verified") val emailVerified: Boolean,
    /** A new address whose link hasn't been opened yet. */
    val pending: PendingEmailDto?,
)

@JsonClass(generateAdapter = true)
data class EmailChangeDto(val email: String, val password: String)

/** The account's address. Opening the link is in [PublicApi], as it may happen signed out. */
interface EmailApi {
    @GET("api/v1/me/email/")
    suspend fun email(): EmailStateDto

    /** Sends a link to the new address, which takes over once it's opened. */
    @POST("api/v1/me/email/")
    suspend fun change(@Body body: EmailChangeDto): EmailStateDto

    @DELETE("api/v1/me/email/")
    suspend fun cancelChange()

    @POST("api/v1/me/email/resend/")
    suspend fun resendChange(): EmailStateDto

    /** A link that confirms the current address. */
    @POST("api/v1/auth/email/verify/")
    suspend fun sendConfirmation()
}
