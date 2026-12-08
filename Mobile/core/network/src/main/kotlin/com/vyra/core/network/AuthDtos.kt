package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class LoginRequest(val login: String, val password: String)

@JsonClass(generateAdapter = true)
data class RegisterRequest(
    val username: String,
    val email: String,
    val password: String,
    @Json(name = "display_name") val displayName: String,
    @Json(name = "birth_date") val birthDate: String,
    @Json(name = "accept_terms") val acceptTerms: Boolean,
)

@JsonClass(generateAdapter = true)
data class TwoFactorRequest(val challenge: String, val code: String)

/** The sign-up fields stay null (and out of the JSON) until the server asks for them. */
@JsonClass(generateAdapter = true)
data class SocialSignInRequest(
    @Json(name = "id_token") val idToken: String,
    val nonce: String,
    val username: String? = null,
    @Json(name = "display_name") val displayName: String? = null,
    @Json(name = "birth_date") val birthDate: String? = null,
    @Json(name = "accept_terms") val acceptTerms: Boolean? = null,
)

@JsonClass(generateAdapter = true)
data class RefreshRequest(val refresh: String)

@JsonClass(generateAdapter = true)
data class PasswordResetRequest(val email: String)

@JsonClass(generateAdapter = true)
data class PasswordResetConfirm(
    val uid: String,
    val token: String,
    @Json(name = "new_password") val newPassword: String,
)

@JsonClass(generateAdapter = true)
data class EmailConfirm(val token: String)

@JsonClass(generateAdapter = true)
data class TokensDto(val access: String, val refresh: String)

@JsonClass(generateAdapter = true)
data class AuthResponse(val user: MeDto, val tokens: TokensDto)

@JsonClass(generateAdapter = true)
data class SocialProvidersDto(val google: Boolean = false, val apple: Boolean = false)

@JsonClass(generateAdapter = true)
data class LegalDocumentDto(val id: String, val kind: String, val title: String, val url: String)

@JsonClass(generateAdapter = true)
data class MeDto(
    val id: String,
    val username: String,
    val email: String,
    @Json(name = "email_verified") val emailVerified: Boolean,
    @Json(name = "display_name") val displayName: String,
    @Json(name = "avatar_url") val avatarUrl: String?,
    @Json(name = "is_verified") val isVerified: Boolean,
    val bio: String,
    val website: String,
    val location: String,
    @Json(name = "is_private") val isPrivate: Boolean,
    @Json(name = "posts_count") val postsCount: Int,
    @Json(name = "followers_count") val followersCount: Int,
    @Json(name = "following_count") val followingCount: Int,
)

/** Only the fields to change: Moshi leaves out nulls. */
@JsonClass(generateAdapter = true)
data class UpdateMeDto(
    val username: String?,
    @Json(name = "display_name") val displayName: String?,
    val bio: String?,
    val website: String?,
    val location: String?,
    @Json(name = "is_private") val isPrivate: Boolean?,
)
