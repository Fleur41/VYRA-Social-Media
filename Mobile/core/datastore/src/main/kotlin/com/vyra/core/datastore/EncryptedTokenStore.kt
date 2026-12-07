package com.vyra.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.vyra.core.common.TokenStore
import com.vyra.core.common.Tokens
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class EncryptedTokenStore(
    private val store: DataStore<Preferences>,
    private val cipher: TokenCipher,
) : TokenStore {

    override val tokens: Flow<Tokens?> = store.data.map { it.read() }.distinctUntilChanged()

    override suspend fun current(): Tokens? = tokens.first()

    override suspend fun save(tokens: Tokens) {
        store.edit { it.write(tokens) }
    }

    override suspend fun replace(old: Tokens, new: Tokens): Boolean {
        var replaced = false
        store.edit {
            replaced = it.read() == old
            if (replaced) it.write(new)
        }
        return replaced
    }

    override suspend fun clearIf(old: Tokens) {
        store.edit { if (it.read() == old) it.clear() }
    }

    override suspend fun clear() {
        store.edit { it.clear() }
    }

    private fun Preferences.read(): Tokens? {
        val access = this[ACCESS]?.let(cipher::decrypt) ?: return null
        val refresh = this[REFRESH]?.let(cipher::decrypt) ?: return null
        return Tokens(access, refresh)
    }

    private fun MutablePreferences.write(tokens: Tokens) {
        this[ACCESS] = cipher.encrypt(tokens.access)
        this[REFRESH] = cipher.encrypt(tokens.refresh)
    }

    private companion object {
        val ACCESS = stringPreferencesKey("access")
        val REFRESH = stringPreferencesKey("refresh")
    }
}
