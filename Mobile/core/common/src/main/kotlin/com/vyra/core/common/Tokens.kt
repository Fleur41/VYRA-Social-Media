package com.vyra.core.common

import kotlinx.coroutines.flow.Flow

data class Tokens(val access: String, val refresh: String) {
    // Keeps tokens out of logs and crash reports.
    override fun toString() = "Tokens(hidden)"
}

/** Where the session's tokens are kept. `null` means signed out. */
interface TokenStore {
    val tokens: Flow<Tokens?>

    suspend fun current(): Tokens?

    suspend fun save(tokens: Tokens)

    /**
     * Stores refreshed tokens only if [old] is still the session, so a refresh that finishes
     * after signing out can't sign the person back in. Returns whether it stored them.
     */
    suspend fun replace(old: Tokens, new: Tokens): Boolean

    /** Ends the session if it is still [old]. */
    suspend fun clearIf(old: Tokens)

    suspend fun clear()
}
