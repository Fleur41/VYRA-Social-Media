package com.vyra.core.network

import okhttp3.RequestBody
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT

/** Endpoints for people who aren't signed in. Calls never carry a token. */
interface PublicApi {
    @POST("api/v1/auth/login/")
    suspend fun login(@Body body: LoginRequest): AuthResponse

    @POST("api/v1/auth/register/")
    suspend fun register(@Body body: RegisterRequest): AuthResponse

    @POST("api/v1/auth/2fa/verify/")
    suspend fun verifyTwoFactor(@Body body: TwoFactorRequest): AuthResponse

    @GET("api/v1/auth/social/providers/")
    suspend fun socialProviders(): SocialProvidersDto

    @POST("api/v1/auth/social/google/")
    suspend fun googleSignIn(@Body body: SocialSignInRequest): AuthResponse

    @POST("api/v1/auth/password/reset/")
    suspend fun requestPasswordReset(@Body body: PasswordResetRequest)

    @POST("api/v1/auth/password/reset/confirm/")
    suspend fun confirmPasswordReset(@Body body: PasswordResetConfirm)

    @POST("api/v1/auth/email/verify/confirm/")
    suspend fun confirmEmail(@Body body: EmailConfirm)

    /** The token comes with the refused sign-in. */
    @POST("api/v1/moderation/suspension/")
    suspend fun suspension(@Body body: SuspensionTokenDto): SuspensionDto

    @POST("api/v1/moderation/suspension/appeal/")
    suspend fun appealSuspension(@Body body: SuspensionAppealDto): AppealDto

    @GET("api/v1/legal/")
    suspend fun legalDocuments(): List<LegalDocumentDto>

    /** Blocking, because OkHttp's authenticator is. */
    @POST("api/v1/auth/token/refresh/")
    fun refresh(@Body body: RefreshRequest): Call<TokensDto>
}

/** Endpoints for the signed-in person. */
interface AccountApi {
    @GET("api/v1/me/")
    suspend fun me(): MeDto

    @PATCH("api/v1/me/")
    suspend fun update(@Body body: UpdateMeDto): MeDto

    @PUT("api/v1/me/avatar/")
    suspend fun setAvatar(@Body body: RequestBody): MeDto

    @DELETE("api/v1/me/avatar/")
    suspend fun removeAvatar()

    @POST("api/v1/auth/logout/")
    suspend fun logout(@Body body: RefreshRequest)
}
