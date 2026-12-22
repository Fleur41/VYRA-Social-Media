package com.vyra.core.data

import java.time.LocalDate

data class Account(
    val id: String,
    val username: String,
    val email: String,
    val emailVerified: Boolean,
    val displayName: String,
    val avatarUrl: String?,
    val isVerified: Boolean,
    val bio: String,
    val website: String,
    val location: String,
    val isPrivate: Boolean,
    val postsCount: Int,
    val followersCount: Int,
    val followingCount: Int,
)

data class LegalDocument(val title: String, val url: String)

/** What every new account needs, whichever way the person signs up. */
data class SignUpDetails(
    val username: String,
    val displayName: String,
    val birthDate: LocalDate,
    val acceptTerms: Boolean,
)

/** Proof from Google that the person owns an account. Valid for about an hour, never stored. */
data class GoogleCredential(val idToken: String, val nonce: String) {
    override fun toString() = "GoogleCredential(hidden)"
}

/** How a sign-in attempt ended when the server understood it. */
sealed interface SignInResult {
    data object SignedIn : SignInResult
    data class TwoFactorNeeded(val challenge: String) : SignInResult

    /** The sign-in was right, but the account is suspended. [token] shows why and takes an appeal, for half an hour. */
    data class Suspended(val token: String) : SignInResult {
        override fun toString() = "Suspended(hidden)"
    }

    /** A new person: ask for the [SignUpDetails]. */
    data class SignUpNeeded(val suggestedUsername: String, val displayName: String, val email: String) : SignInResult
}
